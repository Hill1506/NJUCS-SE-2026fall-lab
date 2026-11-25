import { type AppModel } from '../useAppModel';

export function BookingPage({ model }: { model: AppModel }) {
  const { setPage, busy, draft, setDraft, pending, conflict, run, submit, resetQuote } = model;
  if (!draft) return null;
  return (
    <section>
      <button className="secondary" disabled={busy} onClick={() => setPage('search')}>
        ← 返回查询
      </button>
      <h2>确认预订</h2>
      <p className="muted">
        {draft.checkIn} 至 {draft.checkOut} · {draft.rooms} 间 · {draft.guests} 人
      </p>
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
              className="secondary"
              disabled={busy}
              onClick={() => setPage('orders')}
            >
              查看我的订单
            </button>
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
                const next = {
                  ...draft,
                  confirmedAmount: conflict.currentAmount!,
                };
                setDraft(next);
                void run(() => submit(next, true));
              }}
            >
              接受新报价并提交
            </button>
          </p>
        )}
        <button
          type="button"
          disabled={busy}
          onClick={() => {
            resetQuote();
            setPage('search');
          }}
        >
          放弃本次尝试并重新查询
        </button>
      </form>
    </section>
  );
}
