import { NavLink, useLocation } from 'react-router'
import { Icon } from './look'

/** At the foot of the side panel, or on phones at the end of the library. */
export function FeedbackLink({ phone }: { phone?: boolean }) {
  const { pathname } = useLocation()
  return (
    <NavLink to="/feedback" state={{ from: pathname }} className={phone ? 'feedback-phone' : 'music'}>
      {!phone && <Icon name="feedback" />}{phone ? 'Report a problem or suggest something' : 'Feedback'}
    </NavLink>
  )
}
