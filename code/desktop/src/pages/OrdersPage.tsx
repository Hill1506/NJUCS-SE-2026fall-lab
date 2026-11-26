import { api } from '../api';
import { type AppModel, states } from '../useAppModel';

export function OrdersPage({ model }: { model: AppModel }) {
  const {
    setPage,
    busy,
    orders,
    setSelected,
    setAvailableRooms,
    setAssigned,
    setIdentity,
    setSimulateRefund,
    account,
    token,
    staff,
    run,
    refresh,
  } = model;
  if (!account) return null;
  return (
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
                <td>
                  {states[b.state] || b.state}
                  {b.refundState && (
                    <div>
                      {b.refundState === 'FAILED'
                        ? '退款失败，待重试'
                        : b.refundState === 'COMPLETED'
                          ? '退款已完成'
                          : '退款处理中'}
                    </div>
                  )}
                </td>
                <td>
                  <button
                    disabled={busy}
                    onClick={() =>
                      void run(async () => {
                        setSelected(await api(`/api/bookings/${b.id}`, 'GET', undefined, token));
                        setAssigned([]);
                        setSimulateRefund(false);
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
                        setPage('detail');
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
    </section>
  );
}
