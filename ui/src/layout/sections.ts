export type Section = 'overview' | 'agents' | 'chats' | 'knowledgeBases' | 'evaluation'

/** The sections with a list beside their pages; the overview has none (ADR 105). */
export type ListSection = Exclude<Section, 'overview'>

/** Each section's list route and its name in "Back to …". */
export const LISTS: Record<ListSection, { to: string; name: string }> = {
  agents: { to: '/agent', name: 'agents' },
  chats: { to: '/chat', name: 'chats' },
  knowledgeBases: { to: '/knowledge-base', name: 'knowledge bases' },
  evaluation: { to: '/evaluation', name: 'datasets' },
}

function trimmed(pathname: string) {
  return pathname.length > 1 ? pathname.replace(/\/+$/, '') : pathname
}

/** The side-menu section a path belongs to; `null` for a path no route serves. */
export function sectionOf(pathname: string): Section | null {
  const path = trimmed(pathname)
  if (path === '/agent' || /^\/agent\/[^/]+$/.test(path)) return 'agents'
  if (path === '/') return 'overview'
  if (path === '/chat' || /^\/chat\/[^/]+$/.test(path)) return 'chats'
  if (path === '/knowledge-base' || /^\/knowledge-base\/[^/]+$/.test(path)) return 'knowledgeBases'
  if (path === '/evaluation' || /^\/evaluation\/(run\/|scoring\/)?[^/]+$/.test(path))
    return 'evaluation'
  return null
}

/**
 * Whether a narrow screen shows the section's list here rather than a page (ADR 063): a section's
 * own route does, everything else is an item. A new chat is `/chat/new`, so `/chat` can be
 * the list on a narrow screen while it still opens a new chat beside the list on a wide one.
 */
export function isListRoute(pathname: string): boolean {
  const path = trimmed(pathname)
  return Object.values(LISTS).some((list) => list.to === path)
}
