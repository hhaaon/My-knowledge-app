import { NavLink } from 'react-router'
import { account } from '../api/account'
import { Icon } from './look'

/** Seldom needed, so it stays out of the navigation, next to the music. */
export function AccountLink({ phone }: { phone?: boolean }) {
  return (
    <NavLink to="/account" className={phone ? 'music phone' : 'music'} aria-label="Your account">
      <Icon name="account" />{!phone && account()?.name}
    </NavLink>
  )
}
