import type { Expression, ExpressionInput, PrincipleDetail, PrincipleInput, SourceType } from '../api/api'

export const SOURCE_LABELS: Record<SourceType, string> = {
  BOOK: 'Book',
  VIDEO: 'Video',
  COURSE: 'Course',
  X_POST: 'X post',
  ARTICLE: 'Article',
  OTHER: 'Other',
}

export type PrincipleDraft = { title: string; statement: string; category: string; tags: string }

export const principleDraft = (p?: PrincipleDetail): PrincipleDraft => ({
  title: p?.title ?? '',
  statement: p?.statement ?? '',
  category: p?.category ?? '',
  tags: p?.tags.join(', ') ?? '',
})

export const principleInput = (d: PrincipleDraft): PrincipleInput => ({
  ...d,
  tags: d.tags.split(',').map((t) => t.trim()).filter(Boolean),
})

export type ExpressionDraft = {
  text: string
  comment: string
  person: string
  sourceType: SourceType
  sourceTitle: string
  sourceUrl: string
  locator: string
}

export const expressionDraft = (e?: Partial<Expression>): ExpressionDraft => ({
  text: e?.text ?? '',
  comment: e?.comment ?? '',
  person: e?.person ?? '',
  sourceType: e?.source?.type ?? 'BOOK',
  sourceTitle: e?.source?.title ?? '',
  sourceUrl: e?.source?.url ?? '',
  locator: e?.locator ?? '',
})

export function expressionInput(d: ExpressionDraft): ExpressionInput {
  // A link on its own is still a source; it is shown under its address.
  const title = d.sourceTitle.trim() || d.sourceUrl.trim()
  return {
    text: d.text,
    comment: d.comment,
    person: d.person,
    source: title ? { type: d.sourceType, title, url: d.sourceUrl } : null,
    locator: d.locator,
  }
}

/** Best guess from a link, which the user can change. */
export function guessSourceType(url: string | null): SourceType {
  if (!url) return 'BOOK'
  const host = URL.canParse(url) ? new URL(url).hostname.replace(/^(www|m)\./, '') : ''
  if (host === 'youtube.com' || host === 'youtu.be') return 'VIDEO'
  if (host === 'x.com' || host === 'twitter.com') return 'X_POST'
  return 'ARTICLE'
}
