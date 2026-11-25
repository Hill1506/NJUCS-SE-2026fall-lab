export interface Health {
  service: string;
  database: string;
  schemaVersion: string | null;
  checkedAt: string;
}

declare global {
  interface Window {
    hotel?: { health: () => Promise<Health> };
  }
}

export async function readHealth(): Promise<Health> {
  if (window.hotel) return window.hotel.health();
  const response = await fetch('/api/health', { signal: AbortSignal.timeout(5000) });
  if (!response.ok) throw new Error('服务或数据库尚未就绪');
  return response.json();
}
