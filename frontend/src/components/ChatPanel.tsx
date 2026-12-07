import { Input } from 'antd'
import { useEffect, useRef, useState } from 'react'
import { useVoice } from '../speech/useVoice'
import { ChatMessage } from '../types'

interface Props {
  messages: ChatMessage[]
  loading: boolean
  onSend: (text: string) => void
  onClose?: () => void
}

const QUICK = ['定位到合肥', '只显示高速公路', '导出当前视野的 GeoJSON', '生成道路的矢量切片', '勾选安徽', '放大一点']

export default function ChatPanel({ messages, loading, onSend, onClose }: Props) {
  const [text, setText] = useState('')
  const bottom = useRef<HTMLDivElement>(null)
  const spoken = useRef('')
  const voice = useVoice({
    onInterim: (spokenText) => setText(spokenText),
    onFinal: (spokenText) => {
      if (loading) {
        return
      }
      setText('')
      onSend(spokenText)
    }
  })

  useEffect(() => {
    bottom.current?.scrollIntoView({ behavior: 'smooth' })
  }, [messages, loading])

  useEffect(() => {
    const last = messages[messages.length - 1]
    if (!last || last.role !== 'assistant') {
      return
    }
    const note = last.notes?.[last.notes.length - 1]
    const script = note || last.content
    if (!script || script === spoken.current) {
      return
    }
    spoken.current = script
    voice.speak(script)
  }, [messages, voice])

  function send(value: string) {
    const content = value.trim()
    if (!content || loading) {
      return
    }
    setText('')
    onSend(content)
  }

  return (
    <section className="chat">
      <div className="panel-title">
        <span>地图助手</span>
        {onClose ? <button type="button" className="icon-x" onClick={onClose} aria-label="收起助手">×</button> : null}
      </div>
      <p className="hint">直接说要做的事，地图、导出、切片和入库都会跟着执行。没说清楚时我会先问一句。{voice.hint}</p>
      <div className="quick">
        {QUICK.map((item) => (
          <button key={item} type="button" className="chip" disabled={loading} onClick={() => send(item)}>{item}</button>
        ))}
      </div>
      <div className="messages">
        {messages.length === 0 && (
          <div className="empty-ask">
            <strong>用文字或语音操作这张地图</strong>
            <p>例如「定位到杭州」「按市导出合肥的道路为 KML」「复制 TileJSON」。需要登录的操作会打开登录页，而不是静默失败。</p>
          </div>
        )}
        {messages.map((item, index) => (
          <div key={index} className={`bubble ${item.role}`}>
            {item.role === 'error' ? <div className="bubble-tag">无法完成</div> : null}
            {item.role === 'assistant' && item.source ? <div className="bubble-tag">{item.source === 'model' ? '模型' : '指令'}</div> : null}
            <div className="bubble-text">{item.content}</div>
            {item.notes?.map((note) => <div key={note} className="bubble-note">{note}</div>)}
            {item.choices && item.choices.length > 0 ? (
              <div className="quick choice-row">
                {item.choices.map((choice) => (
                  <button key={choice} type="button" className="chip" disabled={loading} onClick={() => send(choice)}>{choice}</button>
                ))}
              </div>
            ) : null}
            {item.tables?.map((table) => (
              <div key={table.title} className="bubble-table">
                <div className="bubble-table-title">{table.title}</div>
                <table>
                  <thead>
                    <tr>{table.columns.map((column) => <th key={column}>{column}</th>)}</tr>
                  </thead>
                  <tbody>
                    {table.rows.map((row, rowIndex) => (
                      <tr key={rowIndex}>{row.map((cell, cellIndex) => <td key={cellIndex}>{String(cell)}</td>)}</tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ))}
          </div>
        ))}
        {loading ? <div className="bubble assistant pending">正在处理…</div> : null}
        <div ref={bottom} />
      </div>
      {voice.error ? <p className="voice-error">{voice.error}</p> : null}
      <div className="composer">
        <Input.TextArea
          value={text}
          disabled={loading}
          autoSize={{ minRows: 2, maxRows: 4 }}
          placeholder={voice.listening ? '正在听，说完会自动发送' : loading ? '正在等待回复' : '输入指令，Enter 发送'}
          onChange={(event) => setText(event.target.value)}
          onPressEnter={(event) => {
            if (!event.shiftKey) {
              event.preventDefault()
              send(text)
            }
          }}
        />
        <div className="composer-tools">
          <button
            type="button"
            className={voice.listening ? 'mic listening' : 'mic'}
            aria-pressed={voice.listening}
            aria-label={voice.listening ? '停止语音' : '开始语音'}
            disabled={loading}
            onClick={voice.toggleListen}
          >
            {voice.listening ? '停止' : '语音'}
          </button>
          <button
            type="button"
            className={voice.muted ? 'mute off' : 'mute'}
            aria-pressed={voice.muted}
            aria-label={voice.muted ? '打开朗读' : '关闭朗读'}
            disabled={!voice.canSpeak}
            onClick={voice.toggleMute}
          >
            {voice.muted ? '静音' : '朗读'}
          </button>
          <button type="button" className="send" disabled={loading || text.trim().length === 0} onClick={() => send(text)}>
            发送
          </button>
        </div>
      </div>
    </section>
  )
}
