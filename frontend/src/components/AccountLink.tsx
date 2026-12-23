import { useQuery } from '@tanstack/react-query'
import { NavLink } from 'react-router'
import { account } from '../api/account'
import { get, type Report } from '../api/api'
import { Icon } from './look'

/** Seldom needed, so it stays out of the navigation, next to the music. */
export function AccountLink({ phone }: { phone?: boolean }) {
  const reports = useQuery({ queryKey: ['reports'], queryFn: () => get<Report[]>('/reports'), enabled: !!account()?.owner }).data?.length
  return (
    <NavLink to="/account" className={phone ? 'music phone' : 'music'} aria-label="Your account">
      <Icon name="account" />{!phone && account()?.name}
      {!!reports && <span className="badge" aria-label={`${reports} reported`}>{reports}</span>}
    </NavLink>
  )
}
