import { useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import {
  api,
  ApiError,
  readHealth,
  type Account,
  type Booking,
  type Offer,
  type Room,
  type Health,
} from './api';
import './style.css';

const states: Record<string, string> = {
  PENDING_PAYMENT: '待支付',
  PENDING_CONFIRM: '待酒店确认',
  CONFIRMED: '已确认',
  CHECKED_IN: '已入住',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
};
const errors: Record<string, string> = {
  BAD_CREDENTIALS: '账号、密码或登录状态无效',
  LOCKED: '账号已锁定，请15分钟后重试',
  USERNAME_TAKEN: '用户名已存在',
  WEAK_PASSWORD: '密码至少8位，包含字母和数字',
  INVALID_USERNAME: '用户名为3～40位字母、数字或下划线',
  INSUFFICIENT_STOCK: '所选日期库存不足',
  MISSING_CALENDAR: '所选日期尚未开放预订',
  FORBIDDEN: '没有此操作权限',
  CHECKIN_NOT_ALLOWED: '需在住宿日期内，对已确认订单办理入住',
  CHECKIN_DETAILS_REQUIRED: '请核验身份并选择整单所需房间',
  ROOM_NOT_READY: '房间尚未清洁或已被占用',
  CHECKOUT_NOT_ALLOWED: '仅已入住且到达退房日期的订单可退房',
  INVALID_BOOKING_STATE: '订单状态已变化，请刷新列表',
  PAYMENT_EXPIRED: '支付已超时，订单已取消',
  CONFIRMATION_EXPIRED: '酒店确认已超时，订单已取消并退款',
  PAYMENT_FAILED: '模拟支付失败，可在原期限内重试',
  STOP_SELL: '房型已停售',
};
const date = (offset: number) =>
  new Date(Date.now() + offset * 86400000).toLocaleDateString('sv-SE', {
    timeZone: 'Asia/Shanghai',
  });
type Draft = {
  roomTypeId: number;
  checkIn: string;
  checkOut: string;
  rooms: number;
  guests: number;
  contactName: string;
  phone: string;
  guestNames: string;
  confirmSimilar: boolean;
  confirmedAmount: string;
};
function App() {
  const [health, setHealth] = useState<Health | null>(null);
  const [session, setSession] = useState<{ account: Account; token: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const working = useRef(false);
  const [message, setMessage] = useState('');
  const [hotels, setHotels] = useState<{ id: number; name: string; city: string }[]>([]);
  const [hotel, setHotel] = useState('');
  const [checkIn, setCheckIn] = useState(date(0));
  const [checkOut, setCheckOut] = useState(date(1));
  const [rooms, setRooms] = useState(1);
  const [guests, setGuests] = useState(1);
  const [offers, setOffers] = useState<Offer[]>([]);
  const [draft, setDraft] = useState<Draft | null>(null);
  const pending = useRef<{ key: string; body: Draft } | null>(null);
  const [conflict, setConflict] = useState<{ error?: string; currentAmount?: string } | null>(null);
  const [orders, setOrders] = useState<Booking[]>([]);
  const [selected, setSelected] = useState<Booking | null>(null);
  const [availableRooms, setAvailableRooms] = useState<Room[]>([]);
  const [assigned, setAssigned] = useState<number[]>([]);
  const [identity, setIdentity] = useState(false);
  const [refunds, setRefunds] = useState<{ booking_id: number; amount: string; state: string }[]>(
    [],
  );
  const [simulateRefund, setSimulateRefund] = useState(false);
  const account = session?.account ?? null;
  const token = session?.token ?? '';
  const customer = account?.role === 'CUSTOMER';
  const staff = account?.role === 'FRONTDESK' || account?.role === 'MANAGER';

  async function run(work: () => Promise<void>) {
    if (working.current) return;
    working.current = true;
    setBusy(true);
    setMessage('');
    try {
      await work();
    } catch (error) {
      if (error instanceof ApiError) {
        setMessage(errors[error.message] || error.message);
        if (error.status === 401) clearSession();
      } else setMessage('连接失败或响应超时，请检查服务；提交订单后可保留原请求重试。');
    } finally {
      working.current = false;
      setBusy(false);
    }
  }
  useEffect(() => {
    void readHealth()
      .then(setHealth)
      .catch(() => setMessage('请先启动数据库和后端服务'));
    void api<typeof hotels>('/api/hotels')
      .then((list) => {
        setHotels(list);
        setHotel(String(list[0]?.id || ''));
      })
      .catch(() => {});
  }, []);
  async function refresh(auth = token, who = account) {
    if (!who) return;
    if (who.role === 'ADMIN') setRefunds(await api('/api/admin/refunds', 'GET', undefined, auth));
    else setOrders(await api('/api/bookings/mine', 'GET', undefined, auth));
  }
  async function action(name: string, body?: unknown) {
    if (!selected) return;
    const updated = await api<Booking>(`/api/bookings/${selected.id}/${name}`, 'POST', body, token);
    setSelected(updated);
    await refresh();
    setMessage('操作成功');
    if (availableRooms.length)
      setAvailableRooms(
        await api(`/api/stay/rooms?roomTypeId=${updated.roomTypeId}`, 'GET', undefined, token),
      );
  }
  async function submit(next: Draft, newAttempt = false) {
    if (!pending.current || newAttempt) pending.current = { key: crypto.randomUUID(), body: next };
    const request = pending.current;
    try {
      const booking = await api<Booking>('/api/bookings', 'POST', request.body, token, request.key);
      resetBookingAttempt();
      setSelected(booking);
      await refresh();
      setMessage('预订成功，请在15分钟内支付');
    } catch (error) {
      if (error instanceof ApiError && error.status === 409) {
        setConflict(error.data);
        setMessage(errors[error.message] || '请确认下方提示后继续');
      } else throw error;
    }
  }
  function resetQuote() {
    setOffers([]);
    resetBookingAttempt();
  }

  function resetBookingAttempt(next: Draft | null = null) {
    setDraft(next);
    pending.current = null;
    setConflict(null);
  }

  function clearSession() {
    setSession(null);
    resetBookingAttempt();
    setOrders([]);
    setSelected(null);
    setAvailableRooms([]);
    setAssigned([]);
    setIdentity(false);
    setRefunds([]);
    setSimulateRefund(false);
  }

  return (
    <main>
      <header>
        <span className="brand">泊居</span>
        <h1>酒店预订</h1>
        <span>{account ? `${account.username} · ${account.role}` : '欢迎查询酒店'}</span>
        {account && (
          <button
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
      </header>
      <div className="checks">
        <span>
          业务服务 <strong>{health?.service === 'UP' ? '已连接' : '未连接'}</strong>
        </span>
        <span>
          数据库 <strong>{health?.database === 'UP' ? '已连接' : '未连接'}</strong>
        </span>
        <button disabled={busy} onClick={() => void run(async () => setHealth(await readHealth()))}>
          检查连接
        </button>
      </div>
      <p role="status" aria-live="polite" className="notice">
        {busy ? '正在处理…' : message}
      </p>
      {!account && (
        <section>
          <h2>登录 / 顾客注册</h2>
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
      )}
      {(!account || customer) && (
        <section>
          <h2>查询住宿</h2>
          <form
            onSubmit={(event) => {
              event.preventDefault();
              void run(async () => {
                resetQuote();
                const result = await api<{ offers: Offer[] }>(
                  `/api/hotels/${hotel}/quote?checkIn=${checkIn}&checkOut=${checkOut}&rooms=${rooms}&guests=${guests}`,
                );
                setOffers(result.offers);
                if (!result.offers.length) setMessage('当前条件下没有可订房型，请调整日期或人数');
              });
            }}
          >
            <label>
              酒店
              <select
                value={hotel}
                onChange={(e) => {
                  setHotel(e.target.value);
                  resetQuote();
                }}
                required
              >
                {hotels.map((h) => (
                  <option key={h.id} value={h.id}>
                    {h.city} · {h.name}
                  </option>
                ))}
              </select>
            </label>
            <label>
              入住
              <input
                type="date"
                value={checkIn}
                min={date(0)}
                onChange={(e) => {
                  setCheckIn(e.target.value);
                  resetQuote();
                }}
                required
              />
            </label>
            <label>
              退房
              <input
                type="date"
                value={checkOut}
                min={checkIn}
                onChange={(e) => {
                  setCheckOut(e.target.value);
                  resetQuote();
                }}
                required
              />
            </label>
            <label>
              房间
              <input
                type="number"
                min="1"
                max="3"
                value={rooms}
                onChange={(e) => {
                  setRooms(Number(e.target.value));
                  resetQuote();
                }}
              />
            </label>
            <label>
              人数
              <input
                type="number"
                min="1"
                value={guests}
                onChange={(e) => {
                  setGuests(Number(e.target.value));
                  resetQuote();
                }}
              />
            </label>
            <button disabled={busy || !hotel}>查询</button>
          </form>
          {offers.map((o) => (
            <div className="row" key={o.roomTypeId}>
              <span>
                {o.name} · 每间最多{o.capacity}人 · 全部住宿总价 ¥{o.totalAmount}
              </span>
              <button
                disabled={busy || !customer}
                onClick={() => {
                  resetBookingAttempt({
                    roomTypeId: o.roomTypeId,
                    checkIn,
                    checkOut,
                    rooms,
                    guests,
                    confirmedAmount: o.totalAmount,
                    contactName: '',
                    phone: '',
                    guestNames: '',
                    confirmSimilar: false,
                  });
                }}
              >
                选择预订
              </button>
            </div>
          ))}
          {!account && <p>查询无需登录，预订请先登录。</p>}
          {draft && (
            <form
              onSubmit={(e) => {
                e.preventDefault();
                void run(() => submit(draft));
              }}
            >
              <h3>确认总价 ¥{draft.confirmedAmount}</h3>
              {(['contactName', 'phone', 'guestNames'] as const).map((key, i) => (
                <label key={key}>
                  {['联系人', '联系电话', '全部入住人姓名（逗号分隔）'][i]}
                  <input
                    required
                    maxLength={[60, 20, 300][i]}
                    value={draft[key]}
                    disabled={!!pending.current}
                    onChange={(e) => setDraft({ ...draft, [key]: e.target.value })}
                  />
                </label>
              ))}
              <button disabled={busy || !!conflict}>
                {pending.current ? '原请求重试' : '确认并提交订单'}
              </button>
              {conflict?.error === 'SIMILAR_EXISTS' && (
                <p>
                  已有日期重叠的有效订单，请先查看订单列表。
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => void run(() => submit({ ...draft, confirmSimilar: true }, true))}
                  >
                    仍需新增一笔订单
                  </button>
                </p>
              )}
              {conflict?.error === 'PRICE_CHANGED' && (
                <p>
                  总价已变为 ¥{conflict.currentAmount}。
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => {
                      const next = { ...draft, confirmedAmount: conflict.currentAmount! };
                      setDraft(next);
                      void run(() => submit(next, true));
                    }}
                  >
                    接受新报价并提交
                  </button>
                </p>
              )}
              <button type="button" disabled={busy} onClick={resetQuote}>
                放弃本次尝试并重新查询
              </button>
            </form>
          )}
        </section>
      )}
      {account && account.role !== 'ADMIN' && (
        <section>
          <h2>
            {staff ? '本酒店订单' : '我的订单'}{' '}
            <button disabled={busy} onClick={() => void run(() => refresh())}>
              刷新
            </button>
          </h2>
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>订单号</th>
                  <th>住宿日期</th>
                  <th>间数 / 金额</th>
                  <th>状态</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {orders.map((b) => (
                  <tr key={b.id}>
                    <td>{b.id}</td>
                    <td>
                      {b.checkIn} → {b.checkOut}
                    </td>
                    <td>
                      {b.rooms} / ¥{b.amount}
                    </td>
                    <td>{states[b.state] || b.state}</td>
                    <td>
                      <button
                        disabled={busy}
                        onClick={() =>
                          void run(async () => {
                            setSelected(
                              await api(`/api/bookings/${b.id}`, 'GET', undefined, token),
                            );
                            setAssigned([]);
                            setIdentity(false);
                            setAvailableRooms(
                              account.role === 'FRONTDESK'
                                ? await api(
                                    `/api/stay/rooms?roomTypeId=${b.roomTypeId}`,
                                    'GET',
                                    undefined,
                                    token,
                                  )
                                : [],
                            );
                          })
                        }
                      >
                        查看
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {!orders.length && <p>暂无订单。</p>}
          {selected && (
            <article>
              <h3>
                订单 #{selected.id} · {states[selected.state]}
              </h3>
              <p>
                {selected.contactName} · {selected.phone} · ¥{selected.amount}
              </p>
              <p>
                免费取消截止：
                {new Date(selected.cancelDeadline).toLocaleString('zh-CN', {
                  timeZone: 'Asia/Shanghai',
                })}
                （上海时间）；已确认订单逾期取消扣款 {selected.penaltyPercent}
                %。待确认订单取消全额退款。
              </p>
              {customer && selected.state === 'PENDING_PAYMENT' && (
                <button
                  disabled={busy}
                  onClick={() => void run(() => action('pay', { simulateFailure: false }))}
                >
                  模拟支付
                </button>
              )}
              {customer &&
                ['PENDING_PAYMENT', 'PENDING_CONFIRM', 'CONFIRMED'].includes(selected.state) && (
                  <div>
                    <label>
                      <input
                        type="checkbox"
                        checked={simulateRefund}
                        onChange={(e) => setSimulateRefund(e.target.checked)}
                      />
                      模拟退款失败（管理员可重试）
                    </label>
                    <button
                      disabled={busy}
                      onClick={() => {
                        if (window.confirm('确认整单取消？将按页面规则计算退款。'))
                          void run(() =>
                            action('cancel', { simulateRefundFailure: simulateRefund }),
                          );
                      }}
                    >
                      取消整单
                    </button>
                  </div>
                )}
              {staff && selected.state === 'PENDING_CONFIRM' && (
                <>
                  <button
                    disabled={busy}
                    onClick={() => void run(() => action('decision', { accept: true }))}
                  >
                    确认接单
                  </button>
                  <button
                    disabled={busy}
                    onClick={() => void run(() => action('decision', { accept: false }))}
                  >
                    拒单并退款
                  </button>
                </>
              )}
              {account.role === 'FRONTDESK' && (
                <>
                  <h4>房间状态</h4>
                  {availableRooms.map((r) => (
                    <label key={r.id}>
                      <input
                        type="checkbox"
                        disabled={busy || r.state !== 'CLEAN' || selected.state !== 'CONFIRMED'}
                        checked={assigned.includes(r.id)}
                        onChange={(e) =>
                          setAssigned(
                            e.target.checked
                              ? [...assigned, r.id]
                              : assigned.filter((id) => id !== r.id),
                          )
                        }
                      />
                      {r.number} ·{' '}
                      {{ CLEAN: '可入住', OCCUPIED: '已入住', DIRTY: '待清洁' }[r.state]}
                      {r.state === 'DIRTY' && (
                        <button
                          disabled={busy}
                          onClick={() =>
                            void run(async () => {
                              await api(`/api/stay/rooms/${r.id}/clean`, 'POST', undefined, token);
                              setAvailableRooms(
                                await api(
                                  `/api/stay/rooms?roomTypeId=${selected.roomTypeId}`,
                                  'GET',
                                  undefined,
                                  token,
                                ),
                              );
                            })
                          }
                        >
                          标记清洁完成
                        </button>
                      )}
                    </label>
                  ))}
                  {selected.state === 'CONFIRMED' && (
                    <>
                      <label>
                        <input
                          type="checkbox"
                          checked={identity}
                          onChange={(e) => setIdentity(e.target.checked)}
                        />
                        已现场核验全部入住人身份证件
                      </label>
                      <button
                        disabled={busy || !identity || assigned.length !== selected.rooms}
                        onClick={() =>
                          void run(() =>
                            action('check-in', { roomIds: assigned, identityChecked: identity }),
                          )
                        }
                      >
                        整单入住（{assigned.length}/{selected.rooms}）
                      </button>
                    </>
                  )}
                  {selected.state === 'CHECKED_IN' && (
                    <button disabled={busy} onClick={() => void run(() => action('check-out'))}>
                      整单退房
                    </button>
                  )}
                </>
              )}
            </article>
          )}
        </section>
      )}
      {account?.role === 'ADMIN' && (
        <section>
          <h2>
            退款处理{' '}
            <button disabled={busy} onClick={() => void run(() => refresh())}>
              刷新
            </button>
          </h2>
          {refunds.map((r) => (
            <div className="row" key={r.booking_id}>
              订单 #{r.booking_id} · ¥{r.amount} · {r.state === 'FAILED' ? '退款失败' : '已退款'}
              {r.state === 'FAILED' && (
                <button
                  disabled={busy}
                  onClick={() =>
                    void run(async () => {
                      await api(
                        `/api/admin/refunds/${r.booking_id}/retry`,
                        'POST',
                        undefined,
                        token,
                      );
                      await refresh();
                    })
                  }
                >
                  按原金额重试
                </button>
              )}
            </div>
          ))}
        </section>
      )}
      <footer>泊居 · 全部金额为内部模拟 · 整单办理入住与退房</footer>
    </main>
  );
}
createRoot(document.getElementById('root')!).render(<App />);
