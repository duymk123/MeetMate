import { render, screen, within } from '@testing-library/react'
import { expect, it } from 'vitest'
import { PeopleList } from '@/components/features/meeting/people-list'
import type { MeetingParticipant } from '@/lib/api/meetings'

const person = (displayName: string, changes: Partial<MeetingParticipant> = {}): MeetingParticipant => ({
  userId: displayName, displayName, avatarUrl: null, role: 'PARTICIPANT', status: 'JOINED', sendsAudio: true, ...changes,
})
const icons = (name: string) =>
  within(screen.getByText(name).closest('li')!).queryAllByRole('img', { name: /MeetMate/ }).map((icon) => icon.getAttribute('aria-label'))

it('hiện mic, camera đang bật hay tắt của từng người trong phòng', () => {
  render(<PeopleList live camera people={[
    person('Duy', { role: 'HOST', micOn: true, cameraOn: true }),
    person('Trường', { micOn: false, cameraOn: true }),
    person('Nam', { sendsAudio: false }),
    person('Minh', { status: 'LEFT' }),
  ]} />)
  expect(icons('Duy')).toEqual(['Đang bật mic MeetMate', 'Đang bật camera MeetMate'])
  expect(icons('Trường')).toEqual(['Đang tắt mic MeetMate', 'Đang bật camera MeetMate'])
  expect(icons('Nam')).toEqual(['Đang tắt camera MeetMate'])
  expect(icons('Minh')).toEqual([])
})

it('cuộc họp không dùng camera thì không có biểu tượng camera', () => {
  render(<PeopleList live people={[person('Duy', { micOn: true, cameraOn: true })]} />)
  expect(icons('Duy')).toEqual(['Đang bật mic MeetMate'])
})
