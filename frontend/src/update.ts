import { hasConversation } from './components/adviser'
import { isMusicOn } from './components/player'
import { isReading } from './components/speech'

const script = (page: Document) => page.querySelector('script[type=module][src]')?.getAttribute('src')
const running = script(document)

/** Reloading would lose a conversation or text that is not saved yet, or cut off sound. */
const busy = () => isReading() || isMusicOn() || hasConversation() || !!document.querySelector('dialog[open]') ||
  [...document.querySelectorAll<HTMLInputElement | HTMLTextAreaElement>('input:not([type=range]), textarea')].some((field) => field.value)

async function check() {
  if (document.visibilityState !== 'visible') return
  try {
    // Not '/', which the service worker answers with its saved copy.
    const response = await fetch('/index.html', { cache: 'no-store' })
    if (!response.ok) return
    const latest = script(new DOMParser().parseFromString(await response.text(), 'text/html'))
    // Once per version: on a slow connection the reload may open the saved, older page again.
    if (!latest || latest === running || busy() || sessionStorage.getItem('updated-to') === latest) return
    sessionStorage.setItem('updated-to', latest)
    location.reload()
  } catch {
    // The PC cannot be reached; the next opening checks again.
  }
}

/** iPhones keep a Home Screen app in memory for days, so it looks for a new version whenever it is opened. */
export function keepUpToDate() {
  document.addEventListener('visibilitychange', () => void check())
  void check()
}
