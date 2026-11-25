# Electron 主进程与安全桥

| 文件 | 职责 |
|---|---|
| `main.cjs` | 主进程：创建窗口、注册 IPC 处理器、安全设置（contextIsolation、sandbox） |
| `preload.cjs` | 安全桥：用 `contextBridge` 把有限 API 暴露给网页（如 `window.hotel.health`） |

添加新 IPC 通道的三步：在 `main.cjs` 用 `ipcMain.handle` 注册 → 在 `preload.cjs` 暴露 → 在 `src/api.ts` 封装。

为什么：网页被注入恶意代码时，三层防御（CSP + contextIsolation + IPC 白名单）让它无法调用 Node API。
