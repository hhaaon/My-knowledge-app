export function Avatar({ name, large }: { name: string | null; large?: boolean }) {
  const words = name?.trim().split(/\s+/) ?? []
  const initials = [words[0], words.length > 1 ? words[words.length - 1] : ''].map((w) => [...(w ?? '')][0] ?? '').join('')
  return <span className={large ? 'avatar large' : 'avatar'} aria-hidden="true" title={name ?? undefined}>{initials.toUpperCase() || '–'}</span>
}

const PATHS = {
  library: 'M5 4h3v16H5zM10.5 4h3v16h-3zM16 5l3-.8 3.5 15-3 .8z',
  people: 'M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7zM2.5 20c0-3.6 2.9-6 6.5-6s6.5 2.4 6.5 6M16 4.5a3.5 3.5 0 0 1 0 6.200M18 14.5c2.200.8 3.5 2.800 3.5 5.5',
  graph: 'M8.5 6a2.5 2.5 0 1 0-5 0 2.5 2.5 0 1 0 5 0M20.5 10a2.5 2.5 0 1 0-5 0 2.5 2.5 0 1 0 5 0M12.5 18.5a2.5 2.5 0 1 0-5 0 2.5 2.5 0 1 0 5 0M8.4 6.8l7.2 2.4M6.8 8.4l2.4 7.7M16.2 11.8l-4.5 5',
  ask: 'M4 5h16v11H11.5L7 20v-4H4zM9.8 8.9a2.200 2.200 0 1 1 3.100 2c-.6.300-.9.700-.9 1.300M12 13.900v.01',
  music: 'M9 18V5.5l11-2V16M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0M20 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0',
  account: 'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4.500 20.500c0-3.800 3.300-6 7.500-6s7.500 2.200 7.500 6',
  feedback: 'M4 5h16v11H11.5L7 20v-4H4zM8 9h8M8 12h5',
  inbox: 'M3 13l3-8h12l3 8v6H3zM3 13h5l1.5 3h5L16 13h5',
}
export function Icon({ name }: { name: keyof typeof PATHS }) {
  return (
    <svg className="icon" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor"
      strokeWidth="1.7" strokeLinejoin="round" strokeLinecap="round"><path d={PATHS[name]} /></svg>
  )
}
