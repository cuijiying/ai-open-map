import { create } from 'zustand'

export interface ProjectCommand {
  id: number
  op: 'open' | 'save' | 'load' | 'share'
  name?: string
}

let projectSeq = 1

interface ProjectCommandState {
  command: ProjectCommand | null
  send: (command: Omit<ProjectCommand, 'id'>) => void
}

export const useProjectCommands = create<ProjectCommandState>((set) => ({
  command: null,
  send: (command) => set({ command: { ...command, id: projectSeq++ } })
}))
