import { useQuery } from '@tanstack/react-query'
import type { CSSProperties } from 'react'
import { get, type NameCount } from '../api/api'

/** No hue is near the green of buttons and links. Neighbours are far apart, so the first categories are easy to tell from each other. */
const HUES = [45, 15, 265, 75, 335, 225, 125, 300]

/** Returns a style that sets a category's colour. It goes by id, so renaming a category keeps its colour. */
export function useCategoryColor() {
  const categories = useQuery({ queryKey: ['categories'], queryFn: () => get<NameCount[]>('/categories') })
  return (name: string | null): CSSProperties | undefined => {
    const category = categories.data?.find((c) => c.name === name)
    return category && ({ '--spine': `oklch(var(--spine-light) .12 ${HUES[category.id % HUES.length]})` } as CSSProperties)
  }
}
