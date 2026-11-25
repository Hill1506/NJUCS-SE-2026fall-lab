# 前端 React 源码

| 文件 | 职责 |
|---|---|
| `main.tsx` | React 入口 + 根组件 `App` |
| `api.ts` | 封装 HTTP 调用，自动判断 Electron / 浏览器环境 |
| `style.css` | 全局样式 |

M1 起建议分目录：`pages/`、`components/`、`api/`、`hooks/`。

约束：本目录代码在 Chromium 渲染进程运行，**不能用 Node API**，跨域或特权操作走 `window.hotel.xxx` IPC。
