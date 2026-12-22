import { screen, waitFor } from '@testing-library/react'
import { expect, it } from 'vitest'
import { failWith, openApp, pageOf, type Call } from '@/test/open-app'
import { TEST_USERS } from '@/test/users'

// SCR-18 (UC-NOTI-01 A1, UC-NOTI-03) và tab "Người dùng" của SCR-19 (UC-ADM-01).

const TASK = '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11'
const item = (id: string, link: string, read = false) =>
  ({ notificationId: id, type: 'TASK_ASSIGNED', title: 'Bạn được giao việc ' + id, body: 'Viết báo cáo', link, read, createdAt: '2026-12-22T01:00:00Z' })

function notifications({ method, path, body }: Call): unknown {
  if (path === '/notifications') return pageOf([item('n1', 'meetmate://tasks/' + TASK), item('n2', 'https://la.example')])
  if (path.endsWith('/read')) return null
  if (path === '/notifications/read-all') return { updated: 2 }
  if (path === '/notifications/preferences') return method === 'PUT' ? body : { items: [
    { type: 'TEAM_INVITED', email: true, osNotification: true }, { type: 'TASK_ASSIGNED', email: true, osNotification: true }] }
  if (path === '/tasks/' + TASK || path.startsWith('/tasks/' + TASK)) return failWith(404, 'NOT_FOUND')
  return undefined
}

it('mở thông báo thì đánh dấu đã đọc và tới đúng màn hình; link lạ thì không chuyển trang', async () => {
  const app = openApp('/notifications', notifications)
  await app.user.click(await screen.findByRole('button', { name: /giao việc n2/ }))
  expect(app.router.state.location.pathname).toBe('/notifications')
  await app.user.click(screen.getByRole('button', { name: /giao việc n1/ }))
  await waitFor(() => expect(app.router.state.location.pathname).toBe('/tasks/' + TASK))
  expect(app.sent('POST', '/notifications/n1/read')).toHaveLength(1)
})

it('lọc chưa đọc; cài đặt chỉ gửi loại đổi, email lời mời không tắt được', async () => {
  const app = openApp('/notifications', notifications)
  await app.user.click(await screen.findByRole('tab', { name: 'Chưa đọc' }))
  await waitFor(() => expect(app.sent('GET', '/notifications').at(-1)!.query.get('unreadOnly')).toBe('true'))
  await app.user.click(screen.getByRole('tab', { name: 'Cài đặt' }))
  expect(await screen.findByRole('checkbox', { name: 'Email: Lời mời vào nhóm' })).toBeDisabled()
  await app.user.click(screen.getByRole('checkbox', { name: 'Email: Được giao việc' }))
  await app.user.click(screen.getByRole('button', { name: 'Lưu' }))
  await waitFor(() => expect(app.sent('PUT', '/notifications/preferences')[0]!.body)
    .toEqual({ items: [{ type: 'TASK_ASSIGNED', email: false, osNotification: true }] }))
})

it('admin khóa tài khoản phải ghi lý do, không tự khóa mình, mở khóa được', async () => {
  const base = { fullName: 'Nguyễn Minh', email: 'minh@test.local', status: 'ACTIVE', roles: ['USER'], createdAt: '2026-12-01T00:00:00Z' }
  const users = [{ ...base, userId: 'u1' }, { ...base, ...TEST_USERS.admin, fullName: 'Admin thử' }, { ...base, userId: 'u3', email: 'khoa@test.local', status: 'DISABLED' }]
  const app = openApp('/admin', ({ path }) => {
    if (path === '/admin/users') return pageOf(users)
    if (path.startsWith('/admin/users/')) return users[0]
    return failWith(503, 'SERVICE_UNAVAILABLE')
  }, TEST_USERS.admin)
  await app.user.click(await screen.findByRole('tab', { name: 'Người dùng' }))
  await screen.findByText('minh@test.local')
  expect(screen.queryByRole('button', { name: 'Khóa tài khoản ' + TEST_USERS.admin.email })).not.toBeInTheDocument()
  await app.user.click(screen.getByRole('button', { name: 'Khóa tài khoản minh@test.local' }))
  const confirm = await screen.findByRole('button', { name: 'Khóa tài khoản' })
  expect(confirm).toBeDisabled()
  await app.user.type(screen.getByLabelText('Lý do (bắt buộc)'), 'Nghỉ việc')
  await app.user.click(confirm)
  await waitFor(() => expect(app.sent('POST', '/admin/users/u1/disable')[0]!.body).toEqual({ reason: 'Nghỉ việc' }))
  await app.user.click(await screen.findByRole('button', { name: 'Mở khóa khoa@test.local' }))
  await waitFor(() => expect(app.sent('POST', '/admin/users/u3/enable')).toHaveLength(1))
})
