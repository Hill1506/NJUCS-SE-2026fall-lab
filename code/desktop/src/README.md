# 前端 React 源码

| 文件 | 职责 |
|---|---|
| `main.tsx` | React 入口 + 根组件 `App` |
| `api.ts` | 封装 HTTP 调用，自动判断 Electron / 浏览器环境 |
| `style.css` | 全局样式 |

当前轻量实现集中于 main.tsx，覆盖注册登录、查询下单、订单履约和退款处理；会话仅保存在 React 内存。

约束：本目录代码在 Chromium 渲染进程运行，**不能用 Node API**，跨域或特权操作走 `window.hotel.xxx` IPC。
