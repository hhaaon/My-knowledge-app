import { useQuery } from '@tanstack/react-query'
import { api, get, useChange, type Pictures } from '../api/api'
import { ErrorNote } from './ErrorNote'
import { ReportButton } from './ReportButton'

/** Which principles have a picture. Asked again more often while one is being drawn. */
function usePictures() {
  return useQuery({
    queryKey: ['pictures'],
    queryFn: () => get<Pictures>('/pictures'),
    refetchInterval: ({ state: { data } }) =>
      data?.available && (data.drawing !== null || data.pictures.some((p) => p.status === 'WAITING') ? 4000 : 30_000),
  }).data
}

const address = (id: number, version: number) => `/api/principles/${id}/picture?v=${version}`

/** On a card in the library. Nothing is shown until there is a picture. */
export function PictureCover({ id }: { id: number }) {
  const version = usePictures()?.pictures.find((p) => p.principleId === id)?.version
  return version != null && <img className="picture" src={address(id, version)} alt="" loading="lazy" width={768} height={512} />
}

/** On the page of a principle, with what can be done about its picture. */
export function PicturePanel({ id, title }: { id: number; title: string }) {
  const all = usePictures()
  const path = `/principles/${id}/picture`
  const draw = useChange(() => api('POST', path))
  const remove = useChange(() => api('DELETE', path))
  if (!all) return null
  const picture = all.pictures.find((p) => p.principleId === id)
  const drawing = all.drawing === id
  const busy = drawing || picture?.status === 'WAITING'
  if (!all.available && picture?.version == null) return null

  return (
    <figure className="picture-panel">
      {picture?.version != null && (
        <img className="picture" src={address(id, picture.version)} alt={`Illustration for “${title}”`} width={768} height={512} />
      )}
      <figcaption>
        {busy ? (
          <p role="status" className="working">
            {drawing ? 'Drawing on your PC. This can take a few minutes, and you can leave this page.' : 'Waiting for its turn to be drawn.'}
          </p>
        ) : (
          <div className="row tools">
            {all.available && (
              <button className="quiet" disabled={draw.isPending} onClick={() => draw.mutate(undefined)}>
                {picture?.version != null ? 'Draw another picture' : 'Draw a picture'}
              </button>
            )}
            {picture?.version != null && (
              <button className="quiet" disabled={remove.isPending} onClick={() => remove.mutate(undefined)}>Remove picture</button>
            )}
            {picture?.version != null && <span className="muted">Drawn by AI on your PC</span>}
            {picture?.version != null && <ReportButton key={picture.version} kind="PICTURE" content={`Picture for “${title}”`} sends="the title of this principle, not the picture itself" />}
          </div>
        )}
        {picture?.status === 'FAILED' && <p role="alert" className="error">{picture.error}</p>}
        <ErrorNote error={draw.error ?? remove.error} />
      </figcaption>
    </figure>
  )
}
