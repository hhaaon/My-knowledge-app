import { useQuery } from '@tanstack/react-query'
import { api, get, useChange, type Connection } from '../api/api'
import { ask } from './ask'

type End = { id: number; title: string }

/** The user's own connections between principles, and the ways to change them. */
export function useConnections() {
  const query = useQuery({ queryKey: ['connections'], queryFn: () => get<Connection[]>('/connections') })
  const save = useChange((c: Connection) => api('PUT', `/connections/${c.a}/${c.b}`, { note: c.note }))
  const remove = useChange((c: Connection) => api('DELETE', `/connections/${c.a}/${c.b}`))
  const between = (a: number, b: number) =>
    query.data?.find((c) => (c.a === a && c.b === b) || (c.a === b && c.b === a))

  return {
    connections: query.data,
    error: query.error ?? save.error ?? remove.error,
    /** Asks for a reason, starting with the suggested one, then connects. If already connected, this changes the reason. */
    async connect(from: End, to: End, suggested = '') {
      const existing = between(from.id, to.id)
      const note = await ask({
        title: existing ? 'Change the reason' : 'How are these connected?',
        text: `“${from.title}” and “${to.title}”. The reason is optional.`,
        action: existing ? 'Save' : 'Connect',
        value: existing?.note ?? suggested,
        optional: true,
      })
      if (note !== null) save.mutate({ a: from.id, b: to.id, note })
    },
    async disconnect(from: End, to: End) {
      if (await ask({
        title: 'Remove this connection?',
        text: `“${from.title}” and “${to.title}” are both kept.`,
        action: 'Remove',
        danger: true,
      })) remove.mutate({ a: from.id, b: to.id, note: '' })
    },
  }
}
