import { forceCollide, forceLink, forceManyBody, forceSimulation, forceX, forceY } from 'd3-force'
import { polygonHull } from 'd3-polygon'
import type { Connection, NameCount, PrincipleSummary } from '../api/api'

export type GraphNode = {
  key: string
  kind: 'principle' | 'person' | 'tag'
  label: string
  /** The page that shows this node in full. */
  page: string
  radius: number
  principle?: PrincipleSummary
  x: number
  y: number
}
export type GraphLink = { from: GraphNode; to: GraphNode; kind: 'connection' | 'voice' | 'tag'; note: string }
/** The area of one category. */
export type Territory = { category: string | null; nodes: GraphNode[]; outline: string; x: number; top: number }

/** Remembered while the app is open, so the map does not rearrange itself after every change. */
const positions = new Map<string, { x: number; y: number; in?: string | null }>()

/** Labels are wide, so the map is stretched to give them room. */
const STRETCH = 1.3
const EDGE = 38

/**
 * Principles are placed first, each category in an area of its own, so that a place on the map has a meaning.
 * People and tags settle around the principles without moving them, and can be shown or hidden freely.
 */
export function layOut(principles: PrincipleSummary[], people: NameCount[], connections: Connection[]) {
  const ideas = principles.map((p) => ({
    key: `principle-${p.id}`, kind: 'principle', label: p.title, page: `/principles/${p.id}`, principle: p,
    radius: 11 + 3 * Math.min(p.expressionCount, 6),
  }) as GraphNode)
  const byId = new Map(ideas.map((n) => [n.principle!.id, n]))
  const links: GraphLink[] = connections.flatMap((c) => {
    const [from, to] = [byId.get(c.a), byId.get(c.b)]
    return from && to ? [{ from, to, kind: 'connection' as const, note: c.note }] : []
  })
  const byCategory = new Map<string | null, GraphNode[]>()
  for (const n of ideas) byCategory.set(n.principle!.category, [...(byCategory.get(n.principle!.category) ?? []), n])
  const groups = [...byCategory].sort((a, b) => b[1].length - a[1].length)

  const settled = ideas.every((n) => positions.get(n.key)?.in === n.principle!.category)
  if (settled) ideas.forEach((n) => Object.assign(n, { x: positions.get(n.key)!.x, y: positions.get(n.key)!.y }))
  else placeIdeas(groups, links)
  for (const n of ideas) positions.set(n.key, { x: n.x, y: n.y, in: n.principle!.category })

  const others = new Map<string, GraphNode>()
  const add = (from: GraphNode, node: Omit<GraphNode, 'x' | 'y'>, kind: GraphLink['kind']) => {
    if (!others.has(node.key)) others.set(node.key, node as GraphNode)
    links.push({ from, to: others.get(node.key)!, kind, note: '' })
  }
  const personIds = new Map(people.map((p) => [p.name, p.id]))
  for (const from of ideas) {
    for (const name of from.principle!.people) {
      const id = personIds.get(name)
      if (id !== undefined) add(from, { key: `person-${id}`, kind: 'person', label: name, page: `/people/${id}`, radius: 13 }, 'voice')
    }
    for (const tag of from.principle!.tags) {
      add(from, { key: `tag-${tag}`, kind: 'tag', label: `#${tag}`, page: `/?${new URLSearchParams({ tag })}`, radius: 6 }, 'tag')
    }
  }
  for (const kind of ['person', 'tag']) placeAround(ideas, [...others.values()].filter((n) => n.kind === kind), links)

  const territories = groups.map(([category, nodes]): Territory => {
    const around = (x: number, y: number, r: number) => Array.from({ length: 16 }, (_, i): [number, number] => {
      const angle = (i * Math.PI) / 8
      return [x + Math.cos(angle) * r * STRETCH, y + Math.sin(angle) * r]
    })
    const middle = (of: (n: GraphNode) => number) => nodes.reduce((sum, n) => sum + of(n), 0) / nodes.length
    // The round middle keeps a category of two or three ideas from looking like a sausage.
    const outline = polygonHull([
      ...around(middle((n) => n.x), middle((n) => n.y), spread(nodes) + EDGE / 2),
      ...nodes.flatMap((n) => around(n.x, n.y, n.radius + EDGE)),
    ])!
    const top = Math.min(...outline.map(([, y]) => y))
    const highest = outline.filter(([, y]) => y < top + 1)
    return { category, nodes, top, x: highest.reduce((sum, [x]) => sum + x, 0) / highest.length, outline: smooth(outline) }
  })
  return { nodes: [...ideas, ...others.values()], links, territories }
}

const room = (n: GraphNode) => n.radius + 38
/** The radius of the circle that these ideas fill. */
const spread = (nodes: GraphNode[]) => 1.12 * Math.sqrt(nodes.reduce((sum, n) => sum + room(n) ** 2, 0))

function placeIdeas(groups: [string | null, GraphNode[]][], links: GraphLink[]) {
  const areas = groups.map(([category, nodes], i) => ({
    category, nodes, size: spread(nodes) + EDGE,
    // Spiral, largest in the middle.
    x: 200 * Math.sqrt(i) * Math.cos(i * 2.4), y: 200 * Math.sqrt(i) * Math.sin(i * 2.4),
  }))
  const areaOf = new Map(areas.flatMap((a) => a.nodes.map((n) => [n, a])))
  const between = links.map((l) => ({ source: areaOf.get(l.from)!, target: areaOf.get(l.to)! })).filter((l) => l.source !== l.target)
  forceSimulation(areas).stop()
    .force('x', forceX(0).strength(0.08)).force('y', forceY(0).strength(0.05))
    .force('link', forceLink(between).distance(0).strength(0.02))
    .force('collide', forceCollide<(typeof areas)[number]>((a) => a.size + 20).iterations(4)).tick(300)

  for (const { nodes, x, y } of areas) {
    nodes.forEach((n, i) => {
      n.x = x + 60 * Math.sqrt(i) * Math.cos(i * 2.4)
      n.y = y + 60 * Math.sqrt(i) * Math.sin(i * 2.4)
    })
  }
  const all = areas.flatMap((a) => a.nodes)
  forceSimulation(all).stop()
    .force('x', forceX<GraphNode>((n) => areaOf.get(n)!.x).strength(0.14))
    .force('y', forceY<GraphNode>((n) => areaOf.get(n)!.y).strength(0.14))
    // Connected ideas move together inside an area, and towards each other's side across areas.
    .force('link', forceLink(links.map((l) => ({ source: l.from, target: l.to }))).distance(100)
      .strength((l) => (areaOf.get(l.source as GraphNode) === areaOf.get(l.target as GraphNode) ? 0.3 : 0.02)))
    .force('collide', forceCollide<GraphNode>(room).iterations(3)).tick(300)
  all.forEach((n) => { n.x *= STRETCH })
}

function placeAround(ideas: GraphNode[], nodes: GraphNode[], links: GraphLink[]) {
  const missing = nodes.filter((n) => !positions.has(n.key))
  for (const n of nodes) Object.assign(n, { x: positions.get(n.key)?.x, y: positions.get(n.key)?.y })
  if (!missing.length) return
  const mine = new Set(nodes)
  const own = links.filter((l) => mine.has(l.to))
  for (const n of missing) {
    const near = own.filter((l) => l.to === n).map((l) => l.from)
    n.x = near.reduce((sum, i) => sum + i.x, 0) / near.length + 30
    n.y = near.reduce((sum, i) => sum + i.y, 0) / near.length - 50
  }
  const fixed = (n: GraphNode) => ({ x: n.x, y: n.y, fx: n.x, fy: n.y, radius: n.radius })
  const anchors = new Map(ideas.map((n) => [n, fixed(n)]))
  type Placed = { x: number; y: number; radius: number }
  forceSimulation<Placed>([...anchors.values(), ...nodes.map((n) => (missing.includes(n) ? n : fixed(n)))]).stop()
    .force('link', forceLink(own.filter((l) => missing.includes(l.to)).map((l) => ({ source: anchors.get(l.from)!, target: l.to }))).distance(125).strength(0.25))
    .force('repel', forceManyBody().strength(-60).distanceMax(200))
    .force('collide', forceCollide<Placed>((n) => n.radius + 14)).tick(120)
  for (const n of missing) positions.set(n.key, { x: n.x, y: n.y })
}

/** A closed curve that touches the middle of every side. */
function smooth(points: [number, number][]) {
  const middle = (i: number) => {
    const [a, b] = [points[i % points.length], points[(i + 1) % points.length]]
    return `${((a[0] + b[0]) / 2).toFixed(1)} ${((a[1] + b[1]) / 2).toFixed(1)}`
  }
  return `M${middle(0)}${points.map((_, i) => {
    const corner = points[(i + 1) % points.length]
    return `Q${corner[0].toFixed(1)} ${corner[1].toFixed(1)} ${middle(i + 1)}`
  }).join('')}Z`
}

/** Connections are gently curved, so they can be told apart where they cross. */
export function curve({ x: x1, y: y1 }: GraphNode, { x: x2, y: y2 }: GraphNode, bend = 0.12) {
  return `M${x1} ${y1}Q${(x1 + x2) / 2 - (y2 - y1) * bend} ${(y1 + y2) / 2 + (x2 - x1) * bend} ${x2} ${y2}`
}

/** The label in at most two lines of similar length, which fit side by side far better than one long one. */
export function labelLines(text: string) {
  const short = text.length > 38 ? `${text.slice(0, 37).trimEnd()}…` : text
  if (short.length <= 14) return [short]
  let split = -1
  for (let i = short.indexOf(' '); i >= 0; i = short.indexOf(' ', i + 1)) {
    if (split < 0 || Math.abs(i - short.length / 2) < Math.abs(split - short.length / 2)) split = i
  }
  return split < 0 ? [short] : [short.slice(0, split), short.slice(split + 1)]
}

/**
 * The nodes whose labels fit at this zoom without covering each other or the names of the territories, most
 * important first. Labels keep their size on screen, so only the zoom matters, not the position of the map.
 */
export function readableLabels(nodes: GraphNode[], territories: Territory[], k: number, first: Set<GraphNode>) {
  const rank = (n: GraphNode) => (first.has(n) ? 100 : 0) + (n.kind === 'principle' ? n.radius : 0)
  // From far away the names of the territories say enough, unless there are only a few ideas.
  const far = k < 0.45 && nodes.length > 40
  // While something is chosen, its surroundings matter more than those names.
  const taken = first.size ? [] : territories.map((t) => ({ x: t.x * k, y: t.top * k - 8, half: (t.category ?? 'No category').length * 5.5 + 6, tall: 10 }))
  const shown = new Set<GraphNode>()
  for (const n of [...nodes].sort((a, b) => rank(b) - rank(a))) {
    if (far && !first.has(n)) continue
    const x = n.x * k
    const lines = labelLines(n.label)
    const tall = lines.length * 8.5
    const y = (n.y + n.radius) * k + 3 + tall
    const half = Math.max(...lines.map((l) => l.length)) * (n.kind === 'principle' ? 3.9 : 3.5) + 3
    if (taken.some((t) => Math.abs(t.y - y) < t.tall + tall + 1 && Math.abs(t.x - x) < t.half + half)) continue
    if (!first.has(n) && nodes.some((d) => d !== n && (n.kind !== 'principle' || d.kind === 'principle')
      && Math.abs(d.y * k - y) < d.radius * k + tall - 2 && Math.abs(d.x * k - x) < d.radius * k + half - 8)) continue
    taken.push({ x, y, half, tall })
    shown.add(n)
  }
  return shown
}
