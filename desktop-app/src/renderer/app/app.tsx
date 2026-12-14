import { createHashRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'

// Hash router vì bản build chạy từ file://: đường dẫn dạng /teams sẽ hỏng khi tải lại trang.
const router = createHashRouter(routes)

export function App() {
  return (
    <Providers>
      <RouterProvider router={router} />
    </Providers>
  )
}
