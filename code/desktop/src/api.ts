export interface Health {
  service: string;
  database: string;
  schemaVersion: string | null;
  checkedAt: string;
}
export interface Account {
  id: number;
  username: string;
  role: string;
  hotelId: number | null;
}
export interface Booking {
  id: number;
  roomTypeId: number;
  checkIn: string;
  checkOut: string;
  rooms: number;
  amount: string;
  state: string;
  contactName: string;
  phone: string;
  refundState: string | null;
  refundAmount: string | null;
  cancelDeadline: string;
  penaltyPercent: number;
}
export interface Offer {
  roomTypeId: number;
  name: string;
  totalAmount: string;
  capacity: number;
}
export interface Room {
  id: number;
  number: string;
  state: string;
}
interface Request {
  path: string;
  method: string;
  body?: unknown;
  token?: string;
  key?: string;
}
interface Reply {
  status: number;
  data: unknown;
}
declare global {
  interface Window {
    hotel?: { health: () => Promise<Health>; request: (input: Request) => Promise<Reply> };
  }
}
export class ApiError extends Error {
  constructor(
    public status: number,
    public data: { error?: string; currentAmount?: string },
  ) {
    super(data.error || `请求失败（${status}）`);
  }
}
export async function api<T>(
  path: string,
  method = 'GET',
  body?: unknown,
  token?: string,
  key?: string,
): Promise<T> {
  let reply: Reply;
  if (window.hotel) reply = await window.hotel.request({ path, method, body, token, key });
  else {
    const headers: Record<string, string> = { 'Content-Type': 'application/json' };
    if (token) headers.Authorization = `Bearer ${token}`;
    if (key) headers['Idempotency-Key'] = key;
    const response = await fetch(path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(15000),
    });
    const text = await response.text();
    reply = { status: response.status, data: text ? JSON.parse(text) : null };
  }
  if (reply.status >= 400)
    throw new ApiError(reply.status, (reply.data || {}) as { error?: string });
  return reply.data as T;
}
export async function readHealth(): Promise<Health> {
  return window.hotel ? window.hotel.health() : api<Health>('/api/health');
}
