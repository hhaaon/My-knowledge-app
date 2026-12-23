import { useQuery } from '@tanstack/react-query'
import { api, get, useChange } from '../api/api'
import { ErrorNote } from './ErrorNote'

type Registered = { key: string; devices: string[] }

const supported = 'serviceWorker' in navigator && 'PushManager' in window

/** Tells this device when somebody sends feedback, even while the app is closed. */
export function Notifications() {
  const server = useQuery({ queryKey: ['notifications'], queryFn: () => get<Registered>('/notifications') })
  const device = useQuery({
    queryKey: ['push-device'], enabled: supported,
    queryFn: async () => (await (await navigator.serviceWorker.ready).pushManager.getSubscription())?.endpoint ?? null,
  })
  const turnOn = useChange(async () => {
    const { pushManager } = await navigator.serviceWorker.ready
    let subscription: PushSubscription
    try {
      subscription = await pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: server.data!.key })
    } catch (e) {
      if (Notification.permission === 'denied') {
        throw new Error('Notifications are blocked for this app. Allow them in the settings of your device or browser, then try again.')
      }
      // Bound to a key from before, for example after the database was replaced.
      const old = await pushManager.getSubscription()
      if (!old) throw new Error('This browser could not turn on notifications.', { cause: e })
      await old.unsubscribe()
      subscription = await pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: server.data!.key })
    }
    await api('POST', '/notifications', { endpoint: subscription.endpoint }, 30_000)
  })
  const turnOff = useChange(async () => {
    const subscription = await (await navigator.serviceWorker.ready).pushManager.getSubscription()
    if (!subscription) return
    await api('DELETE', '/notifications', { endpoint: subscription.endpoint })
    await subscription.unsubscribe()
  })
  if (!supported) {
    return <p className="muted">To get a notification for new ones on an iPhone, open the app from its icon on the Home Screen. This browser window cannot show them.</p>
  }
  if (!server.data) return <ErrorNote error={server.error} />
  const on = !!device.data && server.data.devices.includes(device.data)
  return (
    <>
      <div className="row">
        {on
          ? <><span className="muted">This device gets a notification for new ones.</span><button type="button" className="quiet" disabled={turnOff.isPending} onClick={() => turnOff.mutate(undefined)}>Turn off</button></>
          : <button type="button" disabled={turnOn.isPending} onClick={() => turnOn.mutate(undefined)}>Notify me on this device</button>}
      </div>
      {turnOn.isSuccess && on && <p role="status">On. A test notification should appear in a moment.</p>}
      <ErrorNote error={turnOn.error ?? turnOff.error} />
    </>
  )
}
