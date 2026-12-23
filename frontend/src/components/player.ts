import { useSyncExternalStore } from 'react'
import { isReading, onSpeechChange } from './speech'

const ARTIST = 'Kimiko Ishizaka, piano'
/** Recordings the pianist gave to the public domain (CC0); see public/music/README.txt. The level evens out how loud they were recorded. */
const PIECES = [
  { file: 'goldberg-aria', title: 'Bach: Goldberg Variations, Aria', level: 1 },
  { file: 'prelude-c-major', title: 'Bach: Prelude in C major', level: 1 },
  { file: 'goldberg-13', title: 'Bach: Goldberg Variation 13', level: 0.75 },
  { file: 'goldberg-03', title: 'Bach: Goldberg Variation 3', level: 0.45 },
  { file: 'goldberg-18', title: 'Bach: Goldberg Variation 18', level: 0.85 },
  { file: 'goldberg-24', title: 'Bach: Goldberg Variation 24', level: 0.55 },
  { file: 'goldberg-09', title: 'Bach: Goldberg Variation 9', level: 0.7 },
]
type State = { on: boolean; piece: number; volume: number; note: string | null }

const saved = Number(localStorage.getItem('music-volume') ?? NaN)
let state: State = { on: false, piece: 0, volume: saved >= 0 && saved <= 1 ? saved : 0.3, note: null }
const listeners = new Set<() => void>()
const audio = new Audio()
audio.preload = 'none'

/** iPhones ignore this and always play at the level of the recording. */
const applyVolume = () => { audio.volume = state.volume * PIECES[state.piece].level }

function set(change: Partial<State>) {
  state = { ...state, ...change }
  listeners.forEach((l) => l())
}

export const isMusicOn = () => state.on
export function useMusic() {
  const now = useSyncExternalStore((l) => { listeners.add(l); return () => { listeners.delete(l) } }, () => state)
  return { ...now, title: PIECES[now.piece].title, artist: ARTIST }
}

/** Plays or pauses to match the state. Music waits while something is read aloud. */
function sync() {
  if (!state.on || isReading()) return audio.pause()
  if (!audio.paused) return
  audio.play().catch((error: Error) => {
    // Another pause or piece came first; that one decides.
    if (error.name !== 'AbortError') set({ on: false, note: 'The music could not be played.' })
  })
}

function choose(piece: number) {
  set({ piece, note: null })
  applyVolume()
  audio.src = `/music/${PIECES[piece].file}.mp3`
  if ('mediaSession' in navigator) {
    navigator.mediaSession.metadata = new MediaMetadata({ title: PIECES[piece].title, artist: ARTIST })
  }
}

/** Must be called from a click the first time, because browsers block sound before one. */
function start() {
  if (!audio.src) choose(state.piece)
  set({ on: true, note: null })
  localStorage.setItem('music', 'on')
  sync()
}

export function toggleMusic() {
  if (!state.on) return start()
  set({ on: false })
  localStorage.removeItem('music')
  sync()
}

export function nextPiece() {
  choose((state.piece + 1) % PIECES.length)
  sync()
}

export function setVolume(volume: number) {
  localStorage.setItem('music-volume', String(volume))
  set({ volume })
  applyVolume()
}

audio.onended = nextPiece
// Paused from outside the app: headphones, the lock screen or a phone call.
audio.onpause = () => { if (audio.paused && !audio.ended && !isReading()) set({ on: false }) }
onSpeechChange(sync)
if ('mediaSession' in navigator) {
  navigator.mediaSession.setActionHandler('play', start)
  navigator.mediaSession.setActionHandler('pause', () => audio.pause())
  navigator.mediaSession.setActionHandler('nexttrack', nextPiece)
}
// Left on last time: it continues with the first click, the earliest moment browsers allow.
if (localStorage.getItem('music') === 'on') {
  document.addEventListener('click', (event) => {
    if (!(event.target as Element).closest('.music')) start()
  }, { once: true, capture: true })
}
