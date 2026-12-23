import { useSyncExternalStore } from 'react'
import { get } from '../api/api'

/** Something the server can read aloud, such as "expression/12". */
export type Speech = `${'principle' | 'expression' | 'profile'}/${number}`
type State = { owner: string | null; now: Speech | null; loading: boolean; note: string | null }

const SILENT: State = { owner: null, now: null, loading: false, note: null }
const audio = new Audio()
const synth = window.speechSynthesis as SpeechSynthesis | undefined
const listeners = new Set<() => void>()
let state = SILENT
/** Raised by every start and stop, so that late events of an earlier reading are ignored. */
let turn = 0
/** Kept here because some browsers forget to report the end of an utterance nobody holds. */
let utterances: SpeechSynthesisUtterance[] = []

function set(change: Partial<State>) {
  state = { ...state, ...change }
  listeners.forEach((l) => l())
}

export function onSpeechChange(l: () => void) {
  listeners.add(l)
  return () => { listeners.delete(l) }
}
export const isReading = () => state.now !== null
export const useSpeech = () => useSyncExternalStore(onSpeechChange, () => state)

export function stop(note: string | null = null, owner: string | null = null) {
  turn++
  audio.pause()
  synth?.cancel()
  set({ ...SILENT, note, owner: note ? owner : null })
}

/** Reads the items one after another. Must be called directly from a click, or iPhones stay silent. */
export function read(owner: string, items: Speech[]) {
  stop()
  // An empty utterance inside the click allows the device's voice to be used later, if it is needed.
  synth?.speak(new SpeechSynthesisUtterance(''))
  const mine = ++turn
  const play = (index: number, note: string | null) => {
    if (mine !== turn) return
    const item = items[index]
    if (!item) return stop(note, owner)
    set({ owner, now: item, loading: true, note })
    const next = () => play(index + 1, note)
    let failed = false
    const fallBack = async () => {
      if (failed || mine !== turn) return
      failed = true
      try {
        const script = await get<{ text: string; recorded: boolean }>(`/speech/${item}/text`)
        if (mine !== turn) return
        if (!synth) return stop('This browser cannot read aloud.', owner)
        note = script.recorded ? 'Read by this device’s own voice, because ElevenLabs could not read this.' : null
        set({ loading: false, note })
        speak(script.text, () => { if (mine === turn) next() })
      } catch (error) {
        if (mine === turn) stop((error as Error).message, owner)
      }
    }
    audio.onplaying = () => { if (mine === turn) set({ loading: false }) }
    audio.onended = next
    audio.onerror = () => { void fallBack() }
    audio.src = `/api/speech/${item}`
    audio.play().catch(() => fallBack())
  }
  play(0, null)
}

function speak(text: string, onEnd: () => void) {
  const letters = text.match(/\p{L}/gu)?.length ?? 1
  const vietnamese = (text.match(/[ăđơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]/gi)?.length ?? 0) / letters > 0.05
  const lang = vietnamese ? 'vi' : 'en'
  const voices = synth!.getVoices().filter((v) => v.lang.toLowerCase().startsWith(lang))
  const voice = voices.find((v) => /natural|premium|enhanced|siri/i.test(v.name)) ?? voices.find((v) => v.default)
  // In sentences: some browsers go silent in the middle of a long utterance.
  utterances = (text.match(/[^.!?\n]+[.!?]*/g) ?? [text]).map((s) => s.trim()).filter(Boolean).map((sentence) => {
    const utterance = new SpeechSynthesisUtterance(sentence)
    utterance.lang = voice?.lang ?? (vietnamese ? 'vi-VN' : 'en-US')
    if (voice) utterance.voice = voice
    utterance.rate = 0.95
    return utterance
  })
  const last = utterances.at(-1)
  if (!last) return onEnd()
  last.onend = onEnd
  last.onerror = onEnd
  utterances.forEach((u) => synth!.speak(u))
}
