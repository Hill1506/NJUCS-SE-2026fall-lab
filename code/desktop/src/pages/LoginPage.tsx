import { api, type Account } from '../api';
import { type AppModel } from '../useAppModel';

export function LoginPage({ model }: { model: AppModel }) {
  const { setPage, setSession, busy, run, refresh } = model;

  return (
    <section>
      <h2>欢迎来到泊居</h2>
      <p className="muted">登录后管理预订，酒店人员使用所属账户登录。</p>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          const data = new FormData(event.currentTarget);
          void run(async () => {
            const credentials = {
              username: String(data.get('username')),
              password: String(data.get('password')),
            };
            if (data.get('register'))
              await api('/api/auth/register', 'POST', {
                ...credentials,
                role: 'CUSTOMER',
                hotelId: null,
              });
            const login = await api<{ token: string; account: Account }>(
              '/api/auth/login',
              'POST',
              credentials,
            );
            setSession(login);
            setPage(
              login.account.role === 'ADMIN'
                ? 'refunds'
                : login.account.role === 'CUSTOMER'
                  ? 'search'
                  : 'orders',
            );
            await refresh(login.token, login.account);
          });
        }}
      >
        <label>
          用户名
          <input name="username" autoComplete="username" required />
        </label>
        <label>
          密码
          <input name="password" type="password" autoComplete="current-password" required />
        </label>
        <label>
          <input name="register" type="checkbox" />
          首次使用，创建顾客账号
        </label>
        <button disabled={busy}>进入</button>
      </form>
    </section>
  );
}
