import { useCallback, useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { readHealth, type Health } from './api';
import './style.css';

function App() {
  const [health, setHealth] = useState<Health | null>(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const check = useCallback(async () => {
    setBusy(true);
    setError('');
    setHealth(null);
    try { setHealth(await readHealth()); }
    catch { setError('无法连接服务，请先启动本地数据库和后端，再重试。'); }
    finally { setBusy(false); }
  }, []);
  useEffect(() => { void check(); }, [check]);
  return <main>
    <header><span className="brand">泊居</span><span>酒店预订 · 开发预览</span></header>
    <section>
      <p className="eyebrow">M0 · 工程运行验证</p>
      <h1>桌面应用已启动</h1>
      <p className="intro">本阶段检查桌面、业务服务与数据库的连接。预订功能将在下一阶段加入。</p>
      <div className="checks" aria-live="polite">
        <p><span>桌面界面</span><strong>已就绪</strong></p>
        <p><span>业务服务</span><strong>{busy ? '连接中…' : health?.service === 'UP' ? '已连接' : '未连接'}</strong></p>
        <p><span>数据库</span><strong>{health?.database === 'UP' ? '已连接' : '等待连接'}</strong></p>
      </div>
      {error && <p role="alert" className="error">{error}</p>}
      <button disabled={busy} onClick={() => void check()}>{busy ? '正在检查…' : '重新检查连接'}</button>
      {health && <p className="timestamp">检查时间：{new Date(health.checkedAt).toLocaleTimeString('zh-CN')}</p>}
    </section>
    <footer>实验三 · 软件实现与构建</footer>
  </main>;
}

createRoot(document.getElementById('root')!).render(<App />);
