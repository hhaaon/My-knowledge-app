import { Icon } from './look'
import { nextPiece, setVolume, toggleMusic, useMusic } from './player'

/** An extra, so it stays out of the navigation: at the foot of the side panel, or on phones an icon in the library. */
export function MusicButton({ phone }: { phone?: boolean }) {
  const { on } = useMusic()
  return (
    <button type="button" className={phone ? 'music phone' : 'music'} aria-label="Music" aria-pressed={on} onClick={toggleMusic}>
      <Icon name="music" />{!phone && 'Music'}
    </button>
  )
}

/** What is playing. Hidden on phones, which have this on their lock screen and set the volume with their own buttons. */
export function NowPlaying() {
  const { on, title, artist, volume, note } = useMusic()
  if (note) return <p role="alert" className="error">{note}</p>
  if (!on) return null
  return (
    <div className="now-playing">
      <p>{title}<br /><span className="muted">{artist}</span></p>
      <div className="row">
        <input type="range" aria-label="Music volume" min="0" max="1" step="0.05" value={volume}
          onChange={(e) => setVolume(Number(e.target.value))} />
        <button type="button" className="quiet" onClick={nextPiece}>Next</button>
      </div>
    </div>
  )
}
