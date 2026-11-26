import { api } from '../api';
import { type AppModel, states } from '../useAppModel';

export function OrderDetailPage({ model }: { model: AppModel }) {
  const {
    setPage,
    busy,
    selected,
    availableRooms,
    setAvailableRooms,
    assigned,
    setAssigned,
    identity,
    setIdentity,
    simulateRefund,
    setSimulateRefund,
    account,
    token,
    customer,
    staff,
    run,
    action,
    setSelected,
  } = model;
  if (!account || !selected) return null;
  return (
    <section>
      <button className="secondary" disabled={busy} onClick={() => setPage('orders')}>
        ← 返回订单列表
      </button>
      <h2>订单详情</h2>
      <button
        className="secondary"
        disabled={busy}
        onClick={() =>
          void run(async () => {
            setSelected(await api(`/api/bookings/${selected.id}`, 'GET', undefined, token));
          })
        }
      >
        刷新订单
      </button>
      <article>
        <h3>
          订单 #{selected.id} · {states[selected.state]}
        </h3>
        <p>
          {selected.contactName} · {selected.phone} · ¥{selected.amount}
        </p>
        {selected.refundState && (
          <p role="status">
            {selected.refundState === 'FAILED'
              ? `退款失败 · 应退 ¥${selected.refundAmount}，等待管理员重试。订单已取消，退款尚未完成。`
              : selected.refundState === 'COMPLETED'
                ? `退款已完成 · ¥${selected.refundAmount}`
                : `退款处理中 · ¥${selected.refundAmount}`}
          </p>
        )}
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
                      action('cancel', {
                        simulateRefundFailure: simulateRefund,
                      }),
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
                      e.target.checked ? [...assigned, r.id] : assigned.filter((id) => id !== r.id),
                    )
                  }
                />
                {r.number} · {{ CLEAN: '可入住', OCCUPIED: '已入住', DIRTY: '待清洁' }[r.state]}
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
                      action('check-in', {
                        roomIds: assigned,
                        identityChecked: identity,
                      }),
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
    </section>
  );
}
