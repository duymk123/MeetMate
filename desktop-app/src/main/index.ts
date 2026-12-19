// Main process: cửa sổ, cấu hình bảo mật, một instance, phiên đăng nhập, khay hệ thống, thông báo Windows, deep link
// (desktop.md, mục "Process", "Cấu hình bảo mật Electron", "Phiên đăng nhập", "Liên kết meetmate://",
// "Cửa sổ, tray, thông báo"). Giữ đúng thứ tự: đổi userData theo MEETMATE_PROFILE, rồi mới xin khóa một instance.

import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import {
  app,
  BrowserWindow,
  desktopCapturer,
  ipcMain,
  Menu,
  nativeImage,
  net,
  Notification,
  safeStorage,
  session,
  shell,
  Tray,
  type IpcMainInvokeEvent,
  type NativeImage,
  type Session,
  type WebContents,
} from 'electron'
import { IPC, type LinkOpen } from '../shared/ipc'
import { createAuthClient } from './auth/auth-client'
import { createAuthManager, type AuthManager } from './auth/auth-manager'
import { createTokenStore } from './auth/token-store'
import { createLoopbackGate } from './capture/loopback-gate'
import { deepLinkFromArgv } from './deep-link'
import { registerAuthIpc } from './ipc/auth'
import { registerCaptureIpc } from './ipc/capture'
import { registerNotifyIpc } from './ipc/notify'
import { createLinkRelay } from './link-relay'
import { createNotifier } from './notifications'
import { createLoopbackHandler } from './platform/win32/loopback'
import { profileUserDataDir, resolveProfile } from './profile'
import {
  devServerSource,
  fileSource,
  isAppOrigin,
  isAppUrl,
  isSafeExternalUrl,
  shouldGrantPermission,
  shouldGrantPermissionCheck,
  type RendererSource,
} from './security'
import { trayMenuTemplate, trayTooltip } from './tray'
import { drawOverlayDot, drawTrayIcon } from './tray-icon'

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

const APP_ID = 'vn.meetmate.desktop'
const PROTOCOL = 'meetmate'

let mainWindow: BrowserWindow | null = null
/** Đặt khi thoát hẳn (menu khay "Thoát", tắt máy, cập nhật). Chưa đặt thì đóng cửa sổ chỉ ẩn xuống khay. */
let quitting = false
/** `link:open` tới trang của cửa sổ chính; link đến trước khi trang tải xong thì chờ. */
const links = createLinkRelay((link) => mainWindow?.webContents.send(IPC.linkOpen, link))
/** Lượt cho phép thu âm hệ thống ở HOST_LOOPBACK (capture:loopback-allow). */
const loopbackGate = createLoopbackGate()
/** Giữ tham chiếu để icon khay không bị dọn rác. */
let tray: Tray | null = null
let unread = 0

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
      // Phòng họp (SCR-11) ở trong cửa sổ này và vẫn chạy khi cửa sổ thu nhỏ hay ẩn xuống khay: không làm chậm timer
      // của gửi audio, nối lại, heartbeat (mục "Realtime" của desktop.md).
      backgroundThrottling: false,
    },
  })
  win.once('ready-to-show', () => win.show())
  win.on('show', () => applyOverlay(win))
  // Đóng cửa sổ chính thì ẩn xuống khay, app vẫn nhận thông báo. Thoát hẳn qua menu khay.
  win.on('close', (event) => {
    if (quitting) return
    event.preventDefault()
    win.hide()
  })
  win.on('closed', () => {
    mainWindow = null
    links.pageGone()
  })
  // Không dùng did-start-loading: sự kiện này phát cả khi đổi hash, sau đó không có did-finish-load.
  win.webContents.on('did-navigate', () => links.pageGone())
  win.webContents.on('render-process-gone', () => links.pageGone())
  win.webContents.on('did-finish-load', () => links.pageLoaded())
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

/**
 * Chỉ cho mic, camera, ghi clipboard từ nguồn giao diện; chụp màn hình chỉ trong lượt cho phép thu âm hệ thống.
 * Mọi quyền khác bị từ chối.
 */
function restrictPermissions(ses: Session): void {
  ses.setPermissionRequestHandler((_contents, permission, callback, details) => {
    callback(shouldGrantPermission(permission, details.requestingUrl, rendererSource, loopbackGate.isOpen()))
  })
  ses.setPermissionCheckHandler((_contents, permission, requestingOrigin) =>
    shouldGrantPermissionCheck(permission, requestingOrigin, rendererSource, loopbackGate.isOpen()),
  )
}

/** Thu âm hệ thống ở HOST_LOOPBACK (mục "Thu âm" của desktop.md). Ngoài Windows, getDisplayMedia bị từ chối. */
function startCapture(ses: Session): void {
  registerCaptureIpc(
    ipcMain,
    {
      allowLoopback: () => loopbackGate.allow(),
      warn: (message) => console.warn(`[capture] ${message}`),
    },
    isTrustedSender,
  )
  if (process.platform !== 'win32') return
  ses.setDisplayMediaRequestHandler(
    createLoopbackHandler({
      gate: loopbackGate,
      getScreens: () => desktopCapturer.getSources({ types: ['screen'], thumbnailSize: { width: 0, height: 0 } }),
      isAppOrigin: (origin) => isAppOrigin(origin, rendererSource),
      warn: (message) => console.warn(`[capture] ${message}`),
    }),
  )
}

/** IPC chỉ nhận từ frame chính đang mở giao diện của app (DA-2). */
function isTrustedSender(event: IpcMainInvokeEvent): boolean {
  const frame = event.senderFrame
  return frame !== null && frame.parent === null && isAppUrl(frame.url, rendererSource)
}

function broadcast(channel: string, payload: unknown): void {
  for (const win of BrowserWindow.getAllWindows()) win.webContents.send(channel, payload)
}

/** Hiện cửa sổ chính, kể cả khi đang ẩn dưới khay hay thu nhỏ. */
function showMainWindow(): void {
  if (!mainWindow) {
    mainWindow = createMainWindow()
    return
  }
  if (mainWindow.isMinimized()) mainWindow.restore()
  if (!mainWindow.isVisible()) mainWindow.show()
  mainWindow.focus()
}

/** Mở một màn hình theo đường dẫn đã kiểm (deep link, bấm thông báo, menu khay). */
function openLink(link: LinkOpen): void {
  showMainWindow()
  links.open(link)
}

/** Đường dẫn của link meetmate:// trong argv. Link sai thì bỏ qua, không ghi link vào log (P13). */
function linkFromArgv(argv: readonly string[]): LinkOpen | null {
  const path = deepLinkFromArgv(argv)
  if (path === null) console.warn('[main] Bỏ qua deep link không hợp lệ')
  return path ? { path } : null
}

/** Ảnh BGRA vẽ ở tray-icon.ts, hai cỡ cho màn hình 100% và 200%. */
function bitmapImage(draw: (size: number) => Buffer, size: number): NativeImage {
  const image = nativeImage.createFromBitmap(draw(size), { width: size, height: size, scaleFactor: 1 })
  image.addRepresentation({ scaleFactor: 2, width: size * 2, height: size * 2, buffer: draw(size * 2) })
  return image
}

let images: { normal: NativeImage; unread: NativeImage; overlay: NativeImage } | null = null

function trayImages(): { normal: NativeImage; unread: NativeImage; overlay: NativeImage } {
  images ??= {
    normal: bitmapImage((size) => drawTrayIcon(size, false), 16),
    unread: bitmapImage((size) => drawTrayIcon(size, true), 16),
    overlay: bitmapImage(drawOverlayDot, 16),
  }
  return images
}

function startTray(auth: AuthManager): void {
  tray = new Tray(trayImages().normal)
  tray.setToolTip(trayTooltip(0))
  tray.on('click', () => showMainWindow())
  tray.on('right-click', () => {
    const menu = trayMenuTemplate(
      { signedIn: auth.isSignedIn(), unread },
      {
        open: () => showMainWindow(),
        openNotifications: () => openLink({ path: '/notifications' }),
        logout: () => void auth.logout(),
        quit: () => {
          quitting = true
          app.quit()
        },
      },
    )
    tray?.popUpContextMenu(Menu.buildFromTemplate(menu))
  })
}

/** Số chưa đọc ở khay (icon có chấm đỏ, tooltip) và chấm đỏ trên nút taskbar. Khay Windows không có badge số. */
function setUnread(count: number): void {
  unread = count
  if (mainWindow) applyOverlay(mainWindow)
  if (!tray) return
  const { normal, unread: withDot } = trayImages()
  tray.setImage(count > 0 ? withDot : normal)
  tray.setToolTip(trayTooltip(count))
}

/** Chấm đỏ trên nút taskbar. Ẩn cửa sổ thì Windows bỏ nút taskbar cùng chấm đỏ, nên đặt lại mỗi lần hiện. */
function applyOverlay(win: BrowserWindow): void {
  win.setOverlayIcon(unread > 0 ? trayImages().overlay : null, unread > 0 ? trayTooltip(unread) : '')
}

/** Thông báo Windows (UC-NOTI-01 bước 4, 5) và số chưa đọc. Renderer quyết định khi nào hiện. */
function startNotifications(): void {
  const notifier = createNotifier({
    create: (options) => new Notification(options),
    isSupported: () => Notification.isSupported(),
    onClick: (link) => (link ? openLink(link) : showMainWindow()),
  })
  registerNotifyIpc(
    ipcMain,
    {
      showNotification: (params) => notifier.show(params),
      setUnread,
      warn: (message) => console.warn(`[notify] ${message}`),
    },
    isTrustedSender,
  )
}

// C08: main giữ refresh token, chỉ gọi /auth/desktop/* của Gateway. Không ghi token ra log.
function startAuth(): AuthManager {
  const manager = createAuthManager({
    client: createAuthClient({
      baseUrl: __MEETMATE_API_BASE_URL__,
      fetch: (url, init) => net.fetch(url, init),
      clientVersion: app.getVersion(),
    }),
    store: createTokenStore(join(app.getPath('userData'), 'session.bin'), safeStorage),
    onTokenRefreshed: (token) => broadcast(IPC.authTokenRefreshed, token),
    onSessionEnded: (reason) => {
      setUnread(0)
      broadcast(IPC.authSessionEnded, { reason })
    },
    onWarning: (message) => console.warn(`[auth] ${message}`),
  })
  registerAuthIpc(ipcMain, manager, isTrustedSender)
  // Có session.bin thì làm mới ngay, song song lúc cửa sổ đang tải (mục "Phiên đăng nhập" của desktop.md).
  void manager.getAccessToken().catch(() => undefined)
  return manager
}

if (!app.requestSingleInstanceLock()) {
  app.quit()
} else {
  // Thông báo Windows cần AppUserModelID. Bản cài dùng appId (bộ cài NSIS tạo lối tắt mang id này); bản dev dùng
  // đường dẫn electron.exe như hướng dẫn của Electron.
  app.setAppUserModelId(app.isPackaged ? APP_ID : process.execPath)
  // Bộ cài đăng ký meetmate:// (protocols trong electron-builder.yml); gọi lại để trỏ đúng bản đang chạy.
  // Bản dev không ghi registry: thử deep link bằng cách chạy instance thứ hai có tham số link.
  if (app.isPackaged) app.setAsDefaultProtocolClient(PROTOCOL)

  const startLink = linkFromArgv(process.argv)
  if (startLink) links.open(startLink)

  app.on('second-instance', (_event, argv) => {
    const link = linkFromArgv(argv)
    if (link) openLink(link)
    else showMainWindow()
  })

  app.on('web-contents-created', (_event, contents) => hardenWebContents(contents))

  app.on('before-quit', () => {
    quitting = true
  })
  app.on('window-all-closed', () => app.quit())

  void app.whenReady().then(() => {
    if (app.isPackaged) Menu.setApplicationMenu(null)
    restrictPermissions(session.defaultSession)
    startCapture(session.defaultSession)
    const auth = startAuth()
    startNotifications()
    startTray(auth)
    app.on('before-quit', () => auth.dispose())
    mainWindow = createMainWindow()
  })
}
