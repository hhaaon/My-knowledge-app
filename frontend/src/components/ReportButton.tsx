import { useMutation } from '@tanstack/react-query'
import { account } from '../api/account'
import { api } from '../api/api'
import { ask } from './ask'
import { ErrorNote } from './ErrorNote'

export type ReportKind = 'ANSWER' | 'WORDING' | 'CONNECTIONS' | 'PICTURE' | 'KEY_POINTS' | 'DOCUMENT_IDEA'

/**
 * Tells the owner about a wrong or offensive AI result. Give it a key that changes with the result.
 * @param sends names what goes along, because it leaves the person's own library
 */
export function ReportButton({ kind, content, sends }: { kind: ReportKind; content: string; sends: string }) {
  const report = useMutation({
    mutationFn: async () => {
      const comment = await ask({
        title: 'What is wrong with it?', action: 'Send report', value: '', optional: true,
        text: account()?.owner ? `Kept on your account page until you delete it: ${sends}, and what you write here.`
          : `The owner of the PC will be able to read ${sends}, and what you write here. Nothing else from your library is sent.`,
      })
      if (comment === null) return false
      await api('POST', '/reports', { kind, content: content.slice(0, 20_000), comment: comment.slice(0, 2000) })
      return true
    },
  })
  if (report.data) return <span role="status" className="muted">Reported. Thank you.</span>
  return (
    <>
      <button type="button" className="quiet report" disabled={report.isPending} onClick={() => report.mutate()}>Report a problem</button>
      <ErrorNote error={report.error} />
    </>
  )
}
