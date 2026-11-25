import { api, type Offer } from '../api';
import { type AppModel, date } from '../useAppModel';

export function SearchPage({ model }: { model: AppModel }) {
  const {
    setPage,
    busy,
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
    account,
    customer,
    run,
    resetQuote,
    resetBookingAttempt,
    setMessage,
  } = model;

  return (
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
              setPage('booking');
            }}
          >
            选择预订
          </button>
        </div>
      ))}
      {!account && (
        <p>
          查询无需登录，预订请先登录。
          <button className="secondary" onClick={() => setPage('login')}>
            前往登录
          </button>
        </p>
      )}
    </section>
  );
}
