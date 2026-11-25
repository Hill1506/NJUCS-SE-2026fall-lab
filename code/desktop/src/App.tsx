import { useRef, useEffect } from 'react';
import { api, readHealth } from './api';
import { useAppModel, type Page } from './useAppModel';
import { LoginPage } from './pages/LoginPage';
import { SearchPage } from './pages/SearchPage';
import { BookingPage } from './pages/BookingPage';
import { OrdersPage } from './pages/OrdersPage';
import { OrderDetailPage } from './pages/OrderDetailPage';
import { RefundsPage } from './pages/RefundsPage';

const roles: Record<string, string> = {
  CUSTOMER: '顾客',
  FRONTDESK: '酒店前台',
  MANAGER: '酒店经理',
  ADMIN: '平台管理员',
};

export function App() {
  const model = useAppModel();
  const {
    account,
    customer,
    page,
    setPage,
    busy,
    message,
    health,
    token,
    run,
    clearSession,
    setHealth,
  } = model;
  const content = useRef<HTMLDivElement>(null);
  useEffect(() => {
    content.current?.focus();
    window.scrollTo(0, 0);
  }, [page]);
  const links: { page: Page; label: string }[] = !account
    ? [
        { page: 'login', label: '登录 / 注册' },
        { page: 'search', label: '查询住宿' },
      ]
    : customer
      ? [
          { page: 'search', label: '查询住宿' },
          { page: 'orders', label: '我的订单' },
        ]
      : account.role === 'ADMIN'
        ? [{ page: 'refunds', label: '退款处理' }]
        : [{ page: 'orders', label: '酒店订单' }];
  if (customer && model.draft) links.push({ page: 'booking', label: '待提交预订' });
  const active = page === 'detail' ? 'orders' : page;
  return (
    <main>
      <header>
        <div className="brand-block">
          <span className="brand">泊居</span>
          <h1>酒店预订</h1>
        </div>
        <div className="account-bar">
          <span className="muted">
            {account ? `${account.username} · ${roles[account.role]}` : '安排一段舒适的住宿'}
          </span>
          {account && (
            <button
              className="secondary"
              disabled={busy}
              onClick={() =>
                void run(async () => {
                  await api('/api/auth/logout', 'POST', undefined, token);
                  clearSession();
                })
              }
            >
              退出登录
            </button>
          )}
        </div>
      </header>
      <nav aria-label="主导航">
        {links.map((link) => (
          <button
            key={link.page}
            aria-current={active === link.page ? 'page' : undefined}
            disabled={busy}
            onClick={() => setPage(link.page)}
          >
            {link.label}
          </button>
        ))}
      </nav>
      <p role="status" aria-live="polite" className="notice">
        {busy ? '正在处理…' : message}
      </p>
      <div ref={content} tabIndex={-1} className="page-content" aria-label="当前页面">
        {page === 'login' && !account && <LoginPage model={model} />}
        {page === 'search' && (!account || customer) && <SearchPage model={model} />}
        {page === 'booking' && customer && <BookingPage model={model} />}
        {page === 'orders' && account && account.role !== 'ADMIN' && <OrdersPage model={model} />}
        {page === 'detail' && account && account.role !== 'ADMIN' && (
          <OrderDetailPage model={model} />
        )}
        {page === 'refunds' && account?.role === 'ADMIN' && <RefundsPage model={model} />}
      </div>
      <footer>
        <span>泊居 · 模拟支付 · 整单入住与退房</span>
        <details>
          <summary>连接状态</summary>
          <div className="checks">
            <span>
              业务服务 <strong>{health?.service === 'UP' ? '已连接' : '未连接'}</strong>
            </span>
            <span>
              数据库 <strong>{health?.database === 'UP' ? '已连接' : '未连接'}</strong>
            </span>
            <button
              className="secondary"
              disabled={busy}
              onClick={() => void run(async () => setHealth(await readHealth()))}
            >
              检查连接
            </button>
          </div>
        </details>
      </footer>
    </main>
  );
}
