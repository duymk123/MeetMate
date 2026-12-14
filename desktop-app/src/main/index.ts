// Main process: cửa sổ, cấu hình bảo mật, một instance (desktop.md, mục "Process" và "Cấu hình bảo mật Electron").
// Giữ đúng thứ tự: đổi userData theo MEETMATE_PROFILE, rồi mới xin khóa một instance.

import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { app, BrowserWindow, Menu, session, shell, type Session, type WebContents } from 'electron'
import { profileUserDataDir, resolveProfile } from './profile'
import {
  devServerSource,
  fileSource,
  isAppUrl,
  isSafeExternalUrl,
  shouldGrantPermission,
  shouldGrantPermissionCheck,
  type RendererSource,
} from './security'

const profile = resolveProfile(process.env.MEETMATE_PROFILE, app.isPackaged)
if (profile.kind === 'profile') {
  app.setPath('userData', profileUserDataDir(app.getPath('appData'), profile.name))
} else if (profile.kind === 'invalid') {
  console.warn(`[main] Bỏ qua MEETMATE_PROFILE: ${profile.reason}`)
}

app.enableSandbox()

const rendererIndexPath = join(__dirname, '../renderer/index.html')
// Bản cài không đọc ELECTRON_RENDERER_URL, để biến môi trường không đổi được nguồn giao diện.
const devServerUrl = app.isPackaged ? undefined : process.env.ELECTRON_RENDERER_URL
const rendererSource: RendererSource = devServerUrl
  ? devServerSource(devServerUrl)
  : fileSource(pathToFileURL(rendererIndexPath).href)

let mainWindow: BrowserWindow | null = null

function createMainWindow(): BrowserWindow {
  const win = new BrowserWindow({
    width: 1280,
    height: 800,
    minWidth: 1024,
    minHeight: 640,
    show: false,
    title: 'MeetMate',
    autoHideMenuBar: true,
    webPreferences: {
      preload: join(__dirname, '../preload/index.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      webSecurity: true,
      webviewTag: false,
      devTools: !app.isPackaged,
    },
  })
  win.once('ready-to-show', () => win.show())
  win.on('closed', () => {
    mainWindow = null
  })
  if (devServerUrl) void win.loadURL(devServerUrl)
  else void win.loadFile(rendererIndexPath)
  return win
}

/** Áp cho mọi webContents: chặn điều hướng khác nguồn giao diện, không mở cửa sổ mới, không nhúng webview. */
function hardenWebContents(contents: WebContents): void {
  const blockForeign = (event: Electron.Event<{ url: string }>): void => {
    if (isAppUrl(event.url, rendererSource)) return
    event.preventDefault()
    // Không ghi URL: link có thể chứa dữ liệu cuộc họp (P13).
    console.warn('[main] Chặn điều hướng ra ngoài nguồn giao diện')
  }
  contents.on('will-navigate', blockForeign)
  contents.on('will-redirect', blockForeign)
  contents.on('will-attach-webview', (event) => event.preventDefault())
  contents.setWindowOpenHandler(({ url }) => {
    if (isSafeExternalUrl(url)) void shell.openExternal(url)
    return { action: 'deny' }
  })
}

/** Chỉ cho mic, camera từ nguồn giao diện; mọi quyền khác bị từ chối. */
function restrictPermissions(ses: Session): void {
  ses.setPermissionRequestHandler((_contents, permission, callback, details) => {
    callback(shouldGrantPermission(permission, details.requestingUrl, rendererSource))
  })
  ses.setPermissionCheckHandler((_contents, permission, requestingOrigin) =>
    shouldGrantPermissionCheck(permission, requestingOrigin, rendererSource),
  )
}

if (!app.requestSingleInstanceLock()) {
  app.quit()
} else {
  app.on('second-instance', () => {
    // NEN-DESK-03 đọc deep link meetmate:// từ argv của instance thứ hai ở đây.
    if (!mainWindow) return
    if (mainWindow.isMinimized()) mainWindow.restore()
    mainWindow.focus()
  })

  app.on('web-contents-created', (_event, contents) => hardenWebContents(contents))

  // Ẩn xuống tray khi đóng cửa sổ thuộc NEN-DESK-03. Hiện tại đóng cửa sổ là thoát app.
  app.on('window-all-closed', () => app.quit())

  void app.whenReady().then(() => {
    if (app.isPackaged) Menu.setApplicationMenu(null)
    restrictPermissions(session.defaultSession)
    mainWindow = createMainWindow()
  })
}
