import { Navigate, type RouteObject } from 'react-router'
import { AdminPage } from '@/app/admin/admin-page'
import { ForgotPasswordPage } from '@/app/auth/forgot-password-page'
import { LoginPage } from '@/app/auth/login-page'
import { RegisterPage } from '@/app/auth/register-page'
import { NotFoundPage } from '@/app/errors/not-found-page'
import { RouteError } from '@/app/errors/route-error'
import { MeetingFocusReportPage } from '@/app/focus/meeting-focus-report-page'
import { MyFocusMeetingPage } from '@/app/focus/my-focus-meeting-page'
import { MyFocusPage } from '@/app/focus/my-focus-page'
import { ParticipantFocusPage } from '@/app/focus/participant-focus-page'
import { GuestOnly, RequireAuth, RequireRole } from '@/app/guards'
import { AppLayout } from '@/app/layouts/app-layout'
import { AuthLayout } from '@/app/layouts/auth-layout'
import { RootLayout } from '@/app/layouts/root-layout'
import { ProfilePage } from '@/app/settings/profile-page'
import { TeamsPage } from '@/app/teams/teams-page'
import { TeamDetailPage } from '@/app/teams/team-detail-page'
import { LiveTranscriptPage } from '@/app/live/live-transcript-page'
import { QuestionsPage } from '@/app/transcripts/questions-page'
import { ReviewPage } from '@/app/transcripts/review-page'
import { ImportPage } from '@/app/teams/import-page'
import { TeamSettingsPage } from '@/app/teams/team-settings-page'

// Bảng route của app. Thêm màn hình theo AGENTS.md: route khách vào nhánh GuestOnly,
// route sau đăng nhập vào nhánh RequireAuth. Đường dẫn phải khớp bảng deep link của desktop.md.

export const routes: RouteObject[] = [
  {
    path: '/',
    element: <RootLayout />,
    errorElement: <RouteError />,
    children: [
      {
        element: <GuestOnly />,
        children: [
          {
            element: <AuthLayout />,
            children: [
              { path: 'login', element: <LoginPage /> },
              { path: 'register', element: <RegisterPage /> },
              { path: 'forgot-password', element: <ForgotPasswordPage /> },
            ],
          },
        ],
      },
      {
        element: <RequireAuth />,
        children: [
          {
            element: <AppLayout />,
            children: [
              { index: true, element: <Navigate to="/teams" replace /> },
              { path: 'teams', element: <TeamsPage /> },
              { path: 'teams/:teamId', element: <TeamDetailPage /> },
              { path: 'meetings/:meetingId/questions', element: <QuestionsPage /> },
              { path: 'meetings/:meetingId/live', element: <LiveTranscriptPage /> },
              { path: 'meetings/:meetingId', element: <ReviewPage /> },
              { path: 'teams/:teamId/import', element: <ImportPage /> },
              { path: 'teams/:teamId/settings', element: <TeamSettingsPage /> },
              { path: 'meetings/:meetingId/focus-report', element: <MeetingFocusReportPage /> },
              { path: 'meetings/:meetingId/focus-report/:userId', element: <ParticipantFocusPage /> },
              { path: 'focus/me', element: <MyFocusPage /> },
              { path: 'focus/me/:meetingId', element: <MyFocusMeetingPage /> },
              { path: 'settings/profile', element: <ProfilePage /> },
              {
                element: <RequireRole role="ADMIN" />,
                children: [{ path: 'admin', element: <AdminPage /> }], // SCR-19
              },
            ],
          },
        ],
      },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]
