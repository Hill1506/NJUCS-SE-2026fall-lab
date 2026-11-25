import { useEffect, useRef, useState } from 'react';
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

export const states: Record<string, string> = {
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
export const date = (offset: number) =>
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
export type Page = 'login' | 'search' | 'booking' | 'orders' | 'detail' | 'refunds';
export function useAppModel() {
  const [page, setPage] = useState<Page>('login');
  const [health, setHealth] = useState<Health | null>(null);
  const [session, setSession] = useState<{
    account: Account;
    token: string;
  } | null>(null);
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
  const [conflict, setConflict] = useState<{
    error?: string;
    currentAmount?: string;
  } | null>(null);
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
      setPage('detail');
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
    setPage('login');
    resetBookingAttempt();
    setOrders([]);
    setSelected(null);
    setAvailableRooms([]);
    setAssigned([]);
    setIdentity(false);
    setRefunds([]);
    setSimulateRefund(false);
  }

  return {
    page,
    setPage,
    health,
    setHealth,
    session,
    setSession,
    busy,
    message,
    hotels,
    hotel,
    setHotel,
    checkIn,
    setCheckIn,
    checkOut,
    setCheckOut,
    rooms,
    setRooms,
    guests,
    setGuests,
    offers,
    setOffers,
    draft,
    setDraft,
    pending,
    conflict,
    orders,
    selected,
    setSelected,
    availableRooms,
    setAvailableRooms,
    assigned,
    setAssigned,
    identity,
    setIdentity,
    refunds,
    simulateRefund,
    setSimulateRefund,
    account,
    token,
    customer,
    staff,
    run,
    refresh,
    action,
    submit,
    resetQuote,
    resetBookingAttempt,
    clearSession,
    setMessage,
  };
}
export type AppModel = ReturnType<typeof useAppModel>;
