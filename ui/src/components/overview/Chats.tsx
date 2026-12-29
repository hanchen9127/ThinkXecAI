import { Link } from 'react-router'
import { type Overview } from '../../api/api'
import { cx } from '../../utils/cx'
import { CARD, HEAD, LINK } from './overviewStyles'
import { When, Empty } from './OverviewParts'

export default function Chats({
  chats,
  hasAgents,
}: {
  chats: Overview['chats']
  hasAgents: boolean
}) {
  if (chats.recent.length === 0) {
    return (
      // Stretched to the intro's height, the note sits in the middle of the card (ADR 106, amended 2026-12-25).
      <Empty className="flex items-center justify-center text-center">
        {hasAgents ? (
          // One span, so the flex note keeps the space between the sentence and the link.
          <span>
            No chats yet.{' '}
            <Link to="/chat/new" className="font-medium text-ink">
              Start a chat
            </Link>
          </span>
        ) : (
          'No chats yet. A chat needs an agent first.'
        )}
      </Empty>
    )
  }
  const title = (chat: (typeof chats.recent)[number]) => chat.title ?? 'New chat'
  const agent = (chat: (typeof chats.recent)[number]) => chat.agentName ?? 'Deleted agent'
  return (
    <section aria-labelledby="overview-chats" className={cx(CARD, 'flex flex-col')}>
      <h2 id="overview-chats" className={HEAD}>
        Carry on
        <Link to="/chat/new" className={cx(LINK, 'text-base font-normal')}>
          New chat
        </Link>
      </h2>
      {/* Three chats show at once, sharing the card's height, which the intro sets; the rest scroll inside the
          card (ADR 106, amended 2026-12-25). The latest is shaded. With basis-0 the list adds nothing to the row's
          height, so five chats never make the card taller than the intro; min-h-48 keeps three rows readable if
          the intro is short. */}
      <ul
        aria-label="Latest chats"
        className="m-0 mt-2 flex min-h-48 flex-1 basis-0 list-none flex-col overflow-y-auto p-0"
      >
        {chats.recent.map((chat, index) => (
          <li key={chat.id} className="h-1/3 shrink-0 pb-1.5">
            <Link
              to={`/chat/${chat.id}`}
              className={cx(
                'flex h-full flex-col justify-center rounded-ui border border-line px-3 text-ink no-underline hover:border-ink',
                index === 0 && 'bg-ground',
              )}
            >
              <b className="truncate font-semibold" title={title(chat)}>
                {title(chat)}
              </b>
              <span className="truncate text-sm text-muted" title={agent(chat)}>
                {agent(chat)}, <When at={chat.updatedAt} />
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  )
}
