import { api } from '../api';
import { type AppModel } from '../useAppModel';

export function RefundsPage({ model }: { model: AppModel }) {
  const { busy, refunds, token, run, refresh } = model;

  return (
    <section>
      <h2>
        退款处理{' '}
        <button disabled={busy} onClick={() => void run(() => refresh())}>
          刷新
        </button>
      </h2>
      {!refunds.length && <p className="empty">暂无退款记录。</p>}
      {refunds.map((r) => (
        <div className="row" key={r.booking_id}>
          订单 #{r.booking_id} · ¥{r.amount} · {r.state === 'FAILED' ? '退款失败' : '已退款'}
          {r.state === 'FAILED' && (
            <button
              disabled={busy}
              onClick={() =>
                void run(async () => {
                  await api(`/api/admin/refunds/${r.booking_id}/retry`, 'POST', undefined, token);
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
  );
}
