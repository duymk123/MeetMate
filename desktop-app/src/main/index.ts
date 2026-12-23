// Main process: cửa sổ, cấu hình bảo mật, một instance, phiên đăng nhập, khay hệ thống, thông báo Windows, deep link
// (desktop.md, mục "Process", "Cấu hình bảo mật Electron", "Phiên đăng nhập", "Liên kết meetmate://",
// "Cửa sổ, tray, thông báo"). Giữ đúng thứ tự: đổi userData theo MEETMATE_PROFILE, rồi mới xin khóa một instance.

import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import {
  app,
  BrowserWindow,
  desktopCapturer,
  dialog,
  ipcMain,
  Menu,
  nativeImage,
  net,
  Notification,
  powerMonitor,
  safeStorage,
  screen,
  session,
  shell,
  Tray,
  type IpcMainInvokeEvent,
  type NativeImage,
  type Session,
  type WebContents,
} from 'electron'
import { autoUpdater } from 'electron-updater'
import { IPC, type LinkOpen, type ScreenChoice } from '../shared/ipc'
import { createAuthClient } from './auth/auth-client'
import { createAuthManager, type AuthManager } from './auth/auth-manager'
import { createTokenStore } from './auth/token-store'
import { createLoopbackGate } from './capture/loopback-gate'
import { createScreenGate } from './capture/screen-gate'
import { deepLinkFromArgv } from './deep-link'
import { registerRecordingIpc } from './ipc/recording'
import { registerSaveIpc } from './ipc/save'
import { registerQuitGuardIpc } from './ipc/quit-guard'
import { registerAuthIpc } from './ipc/auth'
import { registerCaptureIpc } from './ipc/capture'
import { registerFocusIpc } from './ipc/focus'
import { registerNotifyIpc } from './ipc/notify'
import { createLinkRelay } from './link-relay'
import { createCatalogStore } from './monitor/catalog-store'
import { createFocusMonitor, type FocusMonitor } from './monitor/focus-monitor'
import { createNotifier } from './notifications'
import { createDisplayMediaHandler } from './platform/win32/display-media'
import { loadForegroundReader } from './platform/win32/foreground-window'
import { profileUserDataDir, resolveProfile } from './profile'
import {
  devServerSource,
  fileSource,
  isAllowedRequest,
  isAppOrigin,
  isAppUrl,
  isSafeExternalUrl,
  shouldGrantPermission,
  shouldGrantPermissionCheck,
  type RendererSource,
} from './security'
import { trayMenuTemplate, trayTooltip } from './tray'
import { drawOverlayDot, drawTrayIcon } from './tray-icon'
import { startUpdater } from './updater'

const profile = resolveProfile(process.env.MEETMATE_PROFILE, app.isPackaged)
if (profile.kind === 'profile') {
  app.setPath('userData', profileUserDataDir(app.getPath('appData'), profile.name))
} else if (profile.kind === 'invalid') {
  console.warn(`[main] Bỏ qua MEETMATE_PROFILE: ${profile.reason}`)
}

app.enableSandbox()
// Ô chọn ngày giờ của Chromium theo ngôn ngữ app: ngày/tháng/năm, 24 giờ, không theo Windows tiếng Anh.
app.commandLine.appendSwitch('lang', 'vi')

const rendererIndexPath = join(__dirname, '../renderer/index.html')
// Bản cài không đọc ELECTRON_RENDERER_URL, để biến môi trường không đổi được nguồn giao diện.
const devServerUrl = app.isPackaged ? undefined : process.env.ELECTRON_RENDERER_URL
const rendererSource: RendererSource = devServerUrl
  ? devServerSource(devServerUrl)
  : fileSource(pathToFileURL(rendererIndexPath).href)

const APP_ID = 'vn.meetmate.desktop'
const PROTOCOL = 'meetmate'

let mainWindow: BrowserWindow | null = null
let clearRecording: (() => void) | undefined
/** Đặt khi thoát hẳn (menu khay "Thoát", tắt máy, cập nhật). Chưa đặt thì đóng cửa sổ chỉ ẩn xuống khay. */
let quitting = false
/** Đang trong phòng họp: hỏi lại trước khi thoát hẳn từ menu khay (app:quit-guard). */
let inMeeting = false
/** `link:open` tới trang của cửa sổ chính; link đến trước khi trang tải xong thì chờ. */
const links = createLinkRelay((link) => mainWindow?.webContents.send(IPC.linkOpen, link))
/** Lượt cho phép thu âm hệ thống ở HOST_LOOPBACK (capture:loopback-allow). */
const loopbackGate = createLoopbackGate()
/** Lượt cho phép chia sẻ màn hình trong cuộc gọi (capture:screen-allow). */
const screenGate = createScreenGate()
const captureOpen = (): boolean => loopbackGate.isOpen() || screenGate.isOpen()
/** Đọc cửa sổ đang mở và thời gian không thao tác cho giám sát tập trung (focus:start tới focus:stop). */
let focusMonitor: FocusMonitor | null = null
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
  // Trang nhận mẫu không còn thì ngừng đọc cửa sổ (BR-FOCUS-01).
  const pageGone = (): void => {
    inMeeting = false
    links.pageGone()
    focusMonitor?.stop()
  }
  win.on('closed', () => {
    clearRecording?.()
    mainWindow = null
    pageGone()
  })
  // Không dùng did-start-loading: sự kiện này phát cả khi đổi hash, sau đó không có did-finish-load.
  win.webContents.on('did-navigate', pageGone)
  win.webContents.on('render-process-gone', pageGone)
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
    callback(shouldGrantPermission(permission, details.requestingUrl, rendererSource, captureOpen()))
  })
  ses.setPermissionCheckHandler((_contents, permission, requestingOrigin) =>
    shouldGrantPermissionCheck(permission, requestingOrigin, rendererSource, captureOpen()),
  )
}

/** Chặn mọi yêu cầu mạng ngoài Gateway, MinIO, LiveKit và file của app, kể cả từ Web Worker mà CSP không áp dụng. */
function restrictNetwork(ses: Session): void {
  ses.webRequest.onBeforeRequest(({ url }, callback) => {
    const allowed = isAllowedRequest(url, rendererSource, __MEETMATE_BACKEND_ORIGINS__)
    // Không ghi URL: đường dẫn có thể chứa dữ liệu cuộc họp (P13).
    if (!allowed) console.warn('[main] Chặn yêu cầu mạng ra ngoài Gateway, MinIO, LiveKit')
    callback({ cancel: !allowed })
  })
}

/** Màn hình đang cắm, màn hình chính đứng đầu, các màn hình khác từ trái sang phải. */
function listScreens(): ScreenChoice[] {
  if (process.platform !== 'win32') return []
  const primaryId = screen.getPrimaryDisplay().id
  return screen
    .getAllDisplays()
    .sort((a, b) => Number(b.id === primaryId) - Number(a.id === primaryId) || a.bounds.x - b.bounds.x)
    .map(({ id, size, scaleFactor }) => ({
      screenId: String(id),
      width: Math.round(size.width * scaleFactor),
      height: Math.round(size.height * scaleFactor),
      primary: id === primaryId,
    }))
}

/**
 * Thu âm hệ thống ở HOST_LOOPBACK và chia sẻ màn hình trong cuộc gọi (mục "Thu âm", "Gọi video" của desktop.md). Ngoài
 * Windows, getDisplayMedia bị từ chối.
 */
function startCapture(ses: Session): void {
  registerCaptureIpc(
    ipcMain,
    {
      allowLoopback: () => loopbackGate.allow(),
      screens: listScreens,
      allowScreen: (screenId) => screenGate.allow(screenId),
      warn: (message) => console.warn(`[capture] ${message}`),
    },
    isTrustedSender,
  )
  if (process.platform !== 'win32') return
  ses.setDisplayMediaRequestHandler(
    createDisplayMediaHandler({
      loopbackGate,
      screenGate,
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

/** Thoát hẳn. Đang họp thì hỏi lại, vì thoát là ngừng gửi âm thanh và rời phòng sau 2 phút. */
async function confirmQuit(): Promise<void> {
  if (inMeeting) {
    showMainWindow()
    const options = {
      type: 'warning' as const,
      title: 'MeetMate',
      message: 'Bạn đang trong cuộc họp',
      detail: 'Thoát MeetMate sẽ ngừng gửi âm thanh của bạn và ngừng giám sát. Cuộc họp vẫn tiếp tục với người khác.',
      buttons: ['Ở lại', 'Thoát'],
      defaultId: 0,
      cancelId: 0,
    }
    const { response } = mainWindow ? await dialog.showMessageBox(mainWindow, options) : await dialog.showMessageBox(options)
    if (response !== 1) return
  }
  quitting = true
  app.quit()
}

/** Chỉ bản cài mới tự cập nhật. Bản mới lấy từ GitHub Releases (publish trong electron-builder.yml). */
function startUpdates(): void {
  autoUpdater.logger = null
  startUpdater({
    check: () => autoUpdater.checkForUpdates(),
    onDownloaded: (listener) => autoUpdater.on('update-downloaded', (info) => listener(info.version)),
    inMeeting: () => inMeeting,
    ask: async (version) => {
      const options = {
        type: 'info' as const,
        title: 'MeetMate',
        message: `Đã tải xong MeetMate ${version}`,
        detail: 'App đóng, cài bản mới rồi tự mở lại. Chọn "Để sau" thì bản mới được cài khi bạn thoát app.',
        buttons: ['Để sau', 'Cài và mở lại'],
        defaultId: 1,
        cancelId: 0,
      }
      const { response } = mainWindow ? await dialog.showMessageBox(mainWindow, options) : await dialog.showMessageBox(options)
      return response === 1
    },
    install: () => {
      quitting = true
      autoUpdater.quitAndInstall()
    },
    warn: (message) => console.warn('[main] ' + message),
  })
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
        quit: () => void confirmQuit(),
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

/** Tín hiệu S1, S4 của giám sát tập trung (UC-FOCUS-02 bước 3). Ngoài Windows chưa đọc được cửa sổ (C09). */
function startFocusMonitor(): void {
  const warn = (message: string): void => console.warn(`[focus] ${message}`)
  const catalog = createCatalogStore(join(app.getPath('userData'), 'app-catalog.json'), warn)
  const monitor = createFocusMonitor({
    catalog,
    loadReader: async () => (process.platform === 'win32' ? loadForegroundReader(process.pid) : null),
    idleSeconds: () => powerMonitor.getSystemIdleTime(),
    emitForeground: (sample) => mainWindow?.webContents.send(IPC.focusForeground, sample),
    emitIdle: (sample) => mainWindow?.webContents.send(IPC.focusIdle, sample),
    warn,
  })
  powerMonitor.on('lock-screen', () => monitor.setLocked(true))
  powerMonitor.on('unlock-screen', () => monitor.setLocked(false))
  registerFocusIpc(
    ipcMain,
    { start: monitor.start, stop: monitor.stop, updateCatalog: catalog.save, warn },
    isTrustedSender,
  )
  focusMonitor = monitor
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
      clearRecording?.()
      inMeeting = false
      setUnread(0)
      focusMonitor?.stop()
      broadcast(IPC.authSessionEnded, { reason })
    },
    onWarning: (message) => console.warn(`[auth] ${message}`),
  })
  clearRecording = registerRecordingIpc(ipcMain, isTrustedSender, async () => {
    if (!mainWindow) return
    const result = await dialog.showOpenDialog(mainWindow, {
      title: 'Chọn file ghi âm', properties: ['openFile'],
      filters: [{ name: 'Ghi âm', extensions: ['wav', 'mp3', 'm4a', 'webm'] }],
    })
    return result.canceled ? undefined : result.filePaths[0]
  })
  registerSaveIpc(ipcMain, isTrustedSender, async (defaultPath, extension) => {
    if (!mainWindow) return
    const result = await dialog.showSaveDialog(mainWindow, {
      title: 'Lưu biên bản', defaultPath, filters: [{ name: extension.toUpperCase(), extensions: [extension] }],
    })
    return result.canceled ? undefined : result.filePath
  })
  registerQuitGuardIpc(ipcMain, isTrustedSender, (value) => { inMeeting = value })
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
    restrictNetwork(session.defaultSession)
    startCapture(session.defaultSession)
    const auth = startAuth()
    startNotifications()
    startFocusMonitor()
    startTray(auth)
    app.on('before-quit', () => auth.dispose())
    mainWindow = createMainWindow()
    if (app.isPackaged) startUpdates()
  })
}
