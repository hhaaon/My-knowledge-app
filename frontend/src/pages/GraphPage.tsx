import { useMutation, useQuery } from '@tanstack/react-query'
import { select } from 'd3-selection'
import 'd3-transition'
import { zoom, zoomIdentity, zoomTransform, type ZoomBehavior } from 'd3-zoom'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { api, get, type NameCount, type PrincipleSummary } from '../api/api'
import { ErrorNote } from '../components/ErrorNote'
import { curve, labelLines, layOut, readableLabels, type GraphNode } from '../components/graphLayout'
import { PictureCover } from '../components/Picture'
import { ReportButton } from '../components/ReportButton'
import { useCategoryColor } from '../components/useCategoryColor'
import { useConnections } from '../components/useConnections'

const NO_CATEGORY = 'No category'
const count = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`
const still = () => matchMedia('(prefers-reduced-motion: reduce)').matches

export function GraphPage() {
  const principles = useQuery({ queryKey: ['principles', 'all'], queryFn: () => get<PrincipleSummary[]>('/principles') })
  const people = useQuery({ queryKey: ['people'], queryFn: () => get<NameCount[]>('/people') })
  const { connections, error, connect, disconnect } = useConnections()
  const categoryColor = useCategoryColor()
  const [params, setParams] = useSearchParams()
  const [showPeople, setShowPeople] = useState(false)
  const [showTags, setShowTags] = useState(false)
  const [connecting, setConnecting] = useState(false)
  const [search, setSearch] = useState('')
  const [refused, setRefused] = useState<number[]>([])
  const svg = useRef<SVGSVGElement>(null)
  const content = useRef<SVGGElement>(null)
  const panel = useRef<HTMLElement>(null)
  const zooming = useRef<ZoomBehavior<SVGSVGElement, unknown>>(null)
  // Two requests to a small model, which may have to wait for a picture that is being drawn.
  const suggest = useMutation({
    mutationFn: (id: number) => api<{ id: number; reason: string }[]>('POST', `/principles/${id}/connection-suggestions`, undefined, 300_000),
  })

  const graph = useMemo(
    () => principles.data && people.data && connections && layOut(principles.data, people.data, connections),
    [principles.data, people.data, connections],
  )
  const ready = !!graph?.nodes.length
  const ideas = graph?.nodes.filter((n) => n.principle) ?? []
  const selected = graph?.nodes.find((n) => n.key === params.get('on'))
  const links = selected ? graph!.links.filter((l) => l.from === selected || l.to === selected) : []
  const other = (l: { from: GraphNode; to: GraphNode }) => (l.from === selected ? l.to : l.from)
  const mine = links.filter((l) => l.kind === 'connection')
  const rest = links.filter((l) => l.kind !== 'connection')

  // Only for the idea they were asked for, and without those the user has connected or refused since.
  const asked = !!selected?.principle && suggest.variables === selected.principle.id
  const suggestions = (asked && suggest.data ? suggest.data : []).flatMap(({ id, reason }) => {
    const node = ideas.find((n) => n.principle!.id === id)
    return node && !refused.includes(id) && !mine.some((l) => other(l) === node) ? [{ node, reason }] : []
  })

  const words = search.trim().toLowerCase()
  const matches = words
    ? graph?.nodes.filter((n) => `${n.label} ${n.principle?.statement ?? ''}`.toLowerCase().includes(words)) ?? [] : []

  const near = new Set(words ? matches : [...links.flatMap((l) => [l.from, l.to]), ...suggestions.map((s) => s.node)])
  if (selected && !words) near.add(selected)
  // People and tags appear around the chosen idea even when they are otherwise hidden.
  const nodes = graph?.nodes.filter((n) => n.principle || near.has(n) || (n.kind === 'person' ? showPeople : showTags)) ?? []
  const visible = new Set(nodes)

  const latest = useRef({ graph, nodes, selected, near })
  const labelled = useRef(1)
  const showLabels = useCallback(() => {
    const { graph: g, nodes: drawn, near: first } = latest.current
    if (!g || !svg.current) return
    const { k } = zoomTransform(svg.current)
    labelled.current = k
    const shown = readableLabels(drawn, g.territories, k, first)
    content.current!.querySelectorAll('.node').forEach((e, i) => e.toggleAttribute('data-quiet', !shown.has(drawn[i])))
  }, [])
  useEffect(() => {
    latest.current = { graph, nodes, selected, near }
    showLabels()
  })

  // Moving and zooming change the drawing directly: rendering every node again for each step would stutter.
  useEffect(() => {
    if (!ready) return
    const element = svg.current!
    zooming.current = zoom<SVGSVGElement, unknown>().scaleExtent([0.05, 3]).on('zoom', ({ transform }) => {
      content.current!.setAttribute('transform', transform.toString())
      element.style.setProperty('--k', String(transform.k))
      element.toggleAttribute('data-far', transform.k < 0.45)
      if (Math.abs(transform.k / labelled.current - 1) > 0.02) showLabels()
    })
    select(element).call(zooming.current).on('dblclick.zoom', null)
    return () => { select(element).interrupt().on('.zoom', null) }
  }, [ready, showLabels])

  /** The part of the map that nothing covers. On a PC the panel and the tools lie on top of it. */
  const view = () => {
    const { width, height } = svg.current!.getBoundingClientRect()
    const floating = getComputedStyle(panel.current!).position === 'absolute'
    return { left: 0, top: floating ? 76 : 0, right: floating ? width - panel.current!.offsetWidth - 20 : width, bottom: height }
  }

  const move = useCallback((x: number, y: number, k: number, from?: number) => {
    const v = view()
    const target = (scale: number) =>
      zoomIdentity.translate((v.left + v.right) / 2, (v.top + v.bottom) / 2).scale(scale).translate(-x, -y)
    const map = select(svg.current!)
    if (from) zooming.current!.transform(map, target(k * from))
    if (still()) zooming.current!.transform(map, target(k))
    else zooming.current!.transform(map.transition().duration(650), target(k))
  }, [])

  /** Flies to the given nodes. */
  const fit = useCallback((around: GraphNode[], largest: number, from?: number) => {
    if (!around.length) return
    const v = view()
    const xs = around.map((n) => n.x)
    const ys = around.map((n) => n.y)
    const [left, right, top, bottom] = [Math.min(...xs), Math.max(...xs), Math.min(...ys) - 75, Math.max(...ys) + 65]
    // With room for the edge of the areas, and for their names and the labels, which keep their size.
    const k = Math.min(largest, (v.right - v.left - 50) / (right - left + 150), (v.bottom - v.top - 40) / (bottom - top))
    move((left + right) / 2, (top + bottom) / 2, Math.max(0.05, k), from)
  }, [move])

  // Only when the page opens, never because something was added or connected.
  useEffect(() => {
    if (!ready) return
    const { graph: g, selected: chosen, near: around } = latest.current
    if (chosen) fit([...around], 1.2, 0.8)
    else fit(g!.nodes.filter((n) => n.principle), 1.4, 0.8)
  }, [ready, fit])

  // The details below the map make it smaller on a phone, so the chosen dot may need to be brought back.
  const selectedKey = selected?.key
  useEffect(() => {
    const { selected: chosen } = latest.current
    if (!ready || !selectedKey || !chosen) return
    const v = view()
    const now = zoomTransform(svg.current!)
    const [x, y] = now.apply([chosen.x, chosen.y])
    // Too small to read, as when a whole library is on a phone.
    if (now.k < 0.55) return move(chosen.x, chosen.y, 0.9)
    if (x < v.left + 60 || y < v.top + 30 || x > v.right - 60 || y > v.bottom - 50) move(chosen.x, chosen.y, now.k)
  }, [ready, selectedKey, move])

  // New suggestions may be far away.
  const found = suggest.data
  useEffect(() => {
    const { graph: g, selected: chosen } = latest.current
    const ideas = g?.nodes.filter((n) => found?.some((f) => f.id === n.principle?.id))
    if (chosen && ideas?.length) fit([chosen, ...ideas], 1.2)
  }, [found, fit])

  const choose = (node: GraphNode | null) => {
    setConnecting(false)
    setSearch('')
    setParams(node ? { on: node.key } : {}, { replace: true })
  }
  /** Chosen from a list, so it may be anywhere on the map. */
  const flyTo = (node: GraphNode) => {
    choose(node)
    const around = graph!.links.flatMap((l) => (l.from === node ? [l.to] : l.to === node ? [l.from] : []))
    // After the panel has its new size.
    requestAnimationFrame(() => requestAnimationFrame(() => fit([node, ...around], 1.2)))
  }

  const loadError = principles.error ?? people.error ?? error
  if (!graph) return loadError ? <ErrorNote error={loadError} /> : <p>Loading…</p>
  if (!ready) {
    return (
      <>
        <h1>Graph</h1>
        <div className="empty">
          <h2>Nothing to connect yet</h2>
          <p>Your principles appear here as a map, linked to the people who said them.</p>
          <Link className="button primary" to="/inbox">Go to the Inbox</Link>
        </div>
      </>
    )
  }

  function press(node: GraphNode) {
    if (!connecting || !selected?.principle) return choose(node === selected ? null : node)
    if (node === selected || !node.principle) return
    setConnecting(false)
    void connect(selected.principle, node.principle)
  }

  const degree = new Map<GraphNode, number>()
  for (const l of graph.links) {
    if (l.kind === 'connection') for (const n of [l.from, l.to]) degree.set(n, (degree.get(n) ?? 0) + 1)
  }
  const loose = ideas.filter((n) => !degree.has(n))
  const central = [...degree].filter(([, n]) => n > 1).sort((a, b) => b[1] - a[1]).slice(0, 3)
  const made = graph.links.filter((l) => l.kind === 'connection').length

  const state = connecting ? 'connecting' : words ? 'focused searching' : selected ? 'focused' : ''
  return (
    <div className="graph-page">
      <div className="graph-tools">
        <h1>Graph</h1>
        <input type="search" aria-label="Find on the map" placeholder="Find on the map" value={search}
          onChange={(e) => setSearch(e.target.value)}
          onKeyDown={(e) => { if (e.key === 'Enter' && matches[0]) flyTo(matches[0]) }} />
        <button className="chip" aria-pressed={showPeople} onClick={() => setShowPeople(!showPeople)}>People</button>
        <button className="chip" aria-pressed={showTags} onClick={() => setShowTags(!showTags)}>Tags</button>
        <button className="chip" onClick={() => fit(ideas, 1.4)}>Show all</button>
      </div>
      <div className="graph">
        <svg ref={svg} className={state} role="group" aria-label="Map of your principles"
          onClick={(e) => { if (!(e.target as Element).closest('.node, .territory-name')) choose(null) }}>
          <g ref={content}>
            {graph.territories.map((t) => (
              <path key={t.category ?? ''} className="territory" d={t.outline} style={categoryColor(t.category)} />
            ))}
            {graph.links.filter((l) => visible.has(l.from) && visible.has(l.to)
              && (l.kind === 'connection' || links.includes(l) || (l.kind === 'voice' ? showPeople : showTags))).map((l) => (
              <path key={`${l.from.key} ${l.to.key}`} d={curve(l.from, l.to, l.kind === 'connection' ? undefined : 0)}
                className={`line ${l.kind}${links.includes(l) && !words ? ' near' : ''}`} />
            ))}
            {!words && suggestions.map(({ node }) => (
              <path key={`maybe ${node.key}`} d={curve(selected!, node)} className="line maybe near" />
            ))}
            {nodes.map((n) => (
              <g key={n.key} transform={`translate(${n.x} ${n.y})`} role="button" tabIndex={0}
                className={`node ${n.kind}${n === selected ? ' selected' : ''}${near.has(n) ? ' near' : ''}`}
                style={n.principle && categoryColor(n.principle.category)}
                aria-label={n.label} aria-pressed={n === selected}
                onClick={() => press(n)}
                onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); press(n) } }}>
                <circle className="touch" />
                <circle className="dot" r={n.radius} />
                <text y={n.radius}>
                  {labelLines(n.label).map((line, i) => <tspan key={i} x="0" dy="1.2em">{line} </tspan>)}
                </text>
              </g>
            ))}
            {graph.territories.map((t) => (
              <text key={t.category ?? ''} className="territory-name" x={t.x} y={t.top} dy="-.3em" role="button" tabIndex={0}
                aria-label={`Go to ${t.category ?? NO_CATEGORY}`} style={categoryColor(t.category)}
                onClick={() => fit(t.nodes, 1.6)}
                onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); fit(t.nodes, 1.6) } }}>
                {t.category ?? NO_CATEGORY}
              </text>
            ))}
          </g>
        </svg>

        <aside ref={panel} className="card" aria-live="polite">
          <ErrorNote error={loadError} />
          {words && (
            <>
              <p className="muted">{matches.length ? `${matches.length} found` : 'Nothing on the map matches.'}</p>
              <ul className="list found">
                {matches.slice(0, 8).map((n) => (
                  <li key={n.key}><button className="link" onClick={() => flyTo(n)}>{n.label}</button></li>
                ))}
              </ul>
            </>
          )}
          {!words && !selected && (
            <>
              <p>{count(ideas.length, 'idea', 'ideas')}, {count(made, 'connection', 'connections')}. Choose a dot, or a
                category’s name to go there.</p>
              {central.length > 0 && (
                <>
                  <h3>Most connected</h3>
                  <ul className="list found">
                    {central.map(([n, times]) => (
                      <li key={n.key}><button className="link" onClick={() => flyTo(n)}>{n.label}</button> <span className="muted">{times}</span></li>
                    ))}
                  </ul>
                </>
              )}
              {loose.length > 0 && ideas.length > 1 && (
                <>
                  <h3>Not connected yet ({loose.length})</h3>
                  <ul className="list found">
                    {loose.slice(0, 5).map((n) => (
                      <li key={n.key}><button className="link" onClick={() => flyTo(n)}>{n.label}</button></li>
                    ))}
                  </ul>
                </>
              )}
            </>
          )}
          {!words && selected && connecting && (
            <>
              <p>Now choose the principle to connect to <strong>{selected.label}</strong>.</p>
              <button onClick={() => setConnecting(false)}>Cancel</button>
            </>
          )}
          {!words && selected && !connecting && (
            <>
              {selected.principle && <PictureCover id={selected.principle.id} />}
              {selected.principle && (
                <p className="category" style={categoryColor(selected.principle.category)}>
                  {selected.principle.category ?? NO_CATEGORY}
                </p>
              )}
              <h2>{selected.label}</h2>
              {selected.principle?.statement && <p className="clamp">{selected.principle.statement}</p>}
              <div className="row">
                {selected.principle && <button className="primary" onClick={() => setConnecting(true)}>Connect</button>}
                <Link className="button" to={selected.page}>Open</Link>
                <button className="quiet" onClick={() => choose(null)}>Close</button>
              </div>
              {mine.length > 0 && <h3>Connected by you</h3>}
              <ul className="list">
                {mine.map((l) => (
                  <li key={other(l).key} className="connection">
                    <div>
                      <button className="link" onClick={() => flyTo(other(l))}>{other(l).label}</button>
                      {l.note && <p>{l.note}</p>}
                    </div>
                    <button className="quiet" aria-label={`Remove the connection to ${other(l).label}`}
                      onClick={() => disconnect(selected.principle!, other(l).principle!)}>Remove</button>
                  </li>
                ))}
              </ul>
              {selected.principle && ideas.length > 1 && (
                <div className="maybe-list">
                  {suggestions.length > 0 && <h3>Might be connected</h3>}
                  <ul className="list">
                    {suggestions.map(({ node, reason }) => (
                      <li key={node.key} className="connection">
                        <div>
                          <button className="link" onClick={() => flyTo(node)}>{node.label}</button>
                          <p>{reason}</p>
                        </div>
                        <div className="row">
                          <button aria-label={`Connect to ${node.label}`}
                            onClick={() => connect(selected.principle!, node.principle!, reason)}>Connect…</button>
                          <button className="quiet" aria-label={`Do not connect to ${node.label}`}
                            onClick={() => setRefused([...refused, node.principle!.id])}>No</button>
                        </div>
                      </li>
                    ))}
                  </ul>
                  {suggestions.length > 0 && (
                    <ReportButton key={suggest.submittedAt} kind="CONNECTIONS" sends="these titles and reasons"
                      content={[selected.label, ...suggestions.map(({ node, reason }) => `${node.label}: ${reason}`)].join('\n')} />
                  )}
                  {asked && suggest.isPending
                    ? <p role="status" className="working">Reading your other ideas…</p>
                    : (
                      <>
                        {asked && suggest.isSuccess && !suggestions.length && <p className="muted">No other clear connection found.</p>}
                        <button disabled={suggest.isPending}
                          onClick={() => { setRefused([]); suggest.mutate(selected.principle!.id) }}>
                          {asked && suggest.isSuccess ? 'Look again' : 'Find connections'}
                        </button>
                      </>
                    )}
                  {asked && <ErrorNote error={suggest.error} />}
                </div>
              )}
              {rest.length > 0 && (
                <>
                  <h3>{selected.principle ? 'People and tags' : 'Principles'}</h3>
                  <div className="picked">
                    {rest.map((l) => (
                      <button key={other(l).key} className="chip" onClick={() => flyTo(other(l))}>{other(l).label}</button>
                    ))}
                  </div>
                </>
              )}
            </>
          )}
        </aside>
      </div>
    </div>
  )
}
