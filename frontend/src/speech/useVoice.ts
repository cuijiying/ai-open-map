import { useCallback, useEffect, useRef, useState } from 'react'
import { api, authHeader, loadSession } from '../api'
import { SpeechStatus } from '../types'

const MUTE_KEY = 'aomap.ttsMuted'

interface RecognitionResult {
  0: { transcript: string }
  isFinal: boolean
}

interface RecognitionEvent {
  resultIndex: number
  results: ArrayLike<RecognitionResult>
}

interface RecognitionErrorEvent {
  error: string
}

interface Recognition {
  lang: string
  interimResults: boolean
  continuous: boolean
  onresult: ((event: RecognitionEvent) => void) | null
  onerror: ((event: RecognitionErrorEvent) => void) | null
  onend: (() => void) | null
  start: () => void
  stop: () => void
  abort: () => void
}

type RecognitionCtor = new () => Recognition

function recognitionCtor(): RecognitionCtor | null {
  const host = window as Window & { SpeechRecognition?: RecognitionCtor; webkitSpeechRecognition?: RecognitionCtor }
  return host.SpeechRecognition ?? host.webkitSpeechRecognition ?? null
}

function browserRecognition() {
  return recognitionCtor() != null
}

function browserSynthesis() {
  return typeof window.speechSynthesis !== 'undefined'
}

function errorText(code: string) {
  if (code === 'not-allowed' || code === 'service-not-allowed') {
    return '没有麦克风权限。请在浏览器地址栏允许麦克风后再试。'
  }
  if (code === 'no-speech') {
    return '没有听到声音，请再说一次。'
  }
  if (code === 'audio-capture') {
    return '没有找到麦克风。'
  }
  if (code === 'network') {
    return '浏览器的语音服务暂时连不上。可以改用键盘，或配置 SPEECH_STT_URL。'
  }
  return '语音识别没有完成，请再说一次。'
}

export function useVoice(handlers: { onFinal: (text: string) => void; onInterim?: (text: string) => void }) {
  const [listening, setListening] = useState(false)
  const [muted, setMuted] = useState(() => localStorage.getItem(MUTE_KEY) === '1')
  const [error, setError] = useState('')
  const [server, setServer] = useState({ stt: false, tts: false, message: '' })
  const onFinalRef = useRef(handlers.onFinal)
  const onInterimRef = useRef(handlers.onInterim)
  const recognitionRef = useRef<Recognition | null>(null)
  const recorderRef = useRef<MediaRecorder | null>(null)
  const mutedRef = useRef(muted)
  const listeningRef = useRef(listening)
  onFinalRef.current = handlers.onFinal
  onInterimRef.current = handlers.onInterim
  mutedRef.current = muted
  listeningRef.current = listening

  useEffect(() => {
    api<SpeechStatus>('/api/v1/ai/speech/status')
      .then((status) => setServer({ stt: status.serverStt, tts: status.serverTts, message: status.message }))
      .catch(() => setServer({ stt: false, tts: false, message: '' }))
  }, [])

  const speak = useCallback((text: string) => {
    const spoken = text.replace(/\s+/g, ' ').trim()
    if (!spoken || mutedRef.current || listeningRef.current) {
      return
    }
    if (browserSynthesis()) {
      window.speechSynthesis.cancel()
      const utterance = new SpeechSynthesisUtterance(spoken.slice(0, 400))
      utterance.lang = 'zh-CN'
      const voice = window.speechSynthesis.getVoices().find((item) => item.lang.toLowerCase().startsWith('zh'))
      if (voice) {
        utterance.voice = voice
      }
      window.speechSynthesis.speak(utterance)
      return
    }
    if (!server.tts || !loadSession()) {
      return
    }
    api<{ audioBase64: string; contentType: string }>('/api/v1/ai/speech/synthesize', {
      method: 'POST',
      body: JSON.stringify({ text: spoken.slice(0, 500) })
    }).then((result) => {
      const audio = new Audio(`data:${result.contentType};base64,${result.audioBase64}`)
      audio.play().catch(() => setError('朗读没有播放出来。可以先关闭朗读，继续用文字。'))
    }).catch((reason: Error) => setError(reason.message))
  }, [server.tts])

  const stop = useCallback(() => {
    recognitionRef.current?.stop()
    if (recorderRef.current && recorderRef.current.state !== 'inactive') {
      recorderRef.current.stop()
    }
    setListening(false)
  }, [])

  const toggleMute = useCallback(() => {
    setMuted((current) => {
      const next = !current
      localStorage.setItem(MUTE_KEY, next ? '1' : '0')
      if (next) {
        window.speechSynthesis?.cancel()
      }
      return next
    })
  }, [])

  const startRecorder = useCallback(async () => {
    if (!navigator.mediaDevices?.getUserMedia) {
      setError('当前浏览器不能录音。请改用 Chrome 或 Edge。')
      return
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
      const recorder = new MediaRecorder(stream)
      const chunks: Blob[] = []
      recorder.ondataavailable = (event) => {
        if (event.data.size > 0) {
          chunks.push(event.data)
        }
      }
      recorder.onstop = () => {
        stream.getTracks().forEach((track) => track.stop())
        const blob = new Blob(chunks, { type: recorder.mimeType || 'audio/webm' })
        const form = new FormData()
        form.append('file', blob, 'speech.webm')
        fetch('/api/v1/ai/speech/transcribe', { method: 'POST', headers: authHeader(), body: form })
          .then(async (response) => {
            const body = await response.json().catch(() => null)
            if (response.status === 401) {
              setError('请先登录后再使用语音。')
              return
            }
            if (!response.ok || !body || body.code !== 0) {
              throw new Error(body?.message || '语音识别失败')
            }
            const text = String(body.data?.text || '').trim()
            if (text) {
              onFinalRef.current(text)
            } else {
              setError('没有识别到内容，请再说一次。')
            }
          })
          .catch((reason: Error) => setError(reason.message || '语音识别失败'))
      }
      recorderRef.current = recorder
      recorder.start()
      setListening(true)
      setError('')
    } catch (reason) {
      const name = reason instanceof DOMException ? reason.name : ''
      setError(name === 'NotAllowedError' ? '没有麦克风权限。请在浏览器地址栏允许后再试。' : '无法打开麦克风。')
      setListening(false)
    }
  }, [])

  const toggleListen = useCallback(() => {
    if (listeningRef.current) {
      stop()
      return
    }
    setError('')
    const Ctor = recognitionCtor()
    if (Ctor) {
      const recognition = new Ctor()
      recognition.lang = 'zh-CN'
      recognition.interimResults = true
      recognition.continuous = false
      recognition.onresult = (event) => {
        let text = ''
        let final = false
        for (let index = 0; index < event.results.length; index += 1) {
          text += event.results[index][0].transcript
          final = final || event.results[index].isFinal
        }
        const spoken = text.trim()
        if (!spoken) {
          return
        }
        if (final) {
          onFinalRef.current(spoken)
        } else {
          onInterimRef.current?.(spoken)
        }
      }
      recognition.onerror = (event) => {
        setError(errorText(event.error))
        setListening(false)
      }
      recognition.onend = () => setListening(false)
      recognitionRef.current = recognition
      try {
        recognition.start()
        setListening(true)
      } catch {
        setError('语音识别没有启动，请稍后再试。')
        setListening(false)
      }
      return
    }
    if (server.stt) {
      startRecorder().catch(() => setError('无法打开麦克风。'))
      return
    }
    setError(server.message || '当前浏览器没有语音识别。请使用 Chrome 或 Edge，或配置 SPEECH_STT_URL。')
  }, [server.message, server.stt, startRecorder, stop])

  useEffect(() => () => {
    recognitionRef.current?.abort()
    if (recorderRef.current && recorderRef.current.state !== 'inactive') {
      recorderRef.current.stop()
    }
  }, [])

  const hint = browserRecognition()
    ? '点麦克风说中文。回复会朗读，可以关掉声音。'
    : server.stt
      ? '这个浏览器没有自带语音识别，录音会交给已配置的语音服务。'
      : '这个浏览器没有语音识别。请用 Chrome 或 Edge，或配置 SPEECH_STT_URL。朗读会用浏览器自带语音。'

  return {
    listening,
    muted,
    error,
    hint,
    canSpeak: browserSynthesis() || server.tts,
    toggleListen,
    toggleMute,
    speak
  }
}
