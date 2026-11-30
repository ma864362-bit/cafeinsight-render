import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";

const won = value => `₩ ${Math.round(Number(value || 0)).toLocaleString("ko-KR")}`;
const weekday = value => new Intl.DateTimeFormat("ko-KR", { weekday: "short", timeZone: "Asia/Seoul" })
  .format(new Date(`${value}T00:00:00+09:00`));

function StaffTitle({ label, title, description, children }) {
  return <div className="title-row"><div><p className="eyebrow">{label}</p><h1>{title}</h1><p>{description}</p></div>{children}</div>;
}

function StaffTooltip({ active, payload, period }) {
  if (!active || !payload?.length) return null;
  const row = payload[0].payload;
  const label = period === "하루" ? row.time : `${row.date} (${weekday(row.date)})`;
  return <div className="staff-chart-tooltip"><strong>{label}</strong><span>매출 {won(row.sales)}</span><span>주문 {Number(row.orderCount).toLocaleString("ko-KR")}건</span></div>;
}

function StaffRevenueChart({ data, period }) {
  const points = period === "하루" ? data.hourly : data.daily;
  const key = period === "하루" ? "time" : "date";
  const width = period === "한 달" ? 1160 : 560;
  return <div className="staff-chart-scroll"><div style={{ minWidth: width, height: 280 }}>
    <ResponsiveContainer width="100%" height="100%"><BarChart data={points} margin={{ top: 12, right: 12, left: 0, bottom: period === "한 달" ? 48 : 12 }}>
      <CartesianGrid stroke="#e8eee9" vertical={false} />
      <XAxis dataKey={key} interval={0} tickFormatter={value => period === "하루" ? value : value.slice(5)} angle={period === "한 달" ? -45 : 0} textAnchor={period === "한 달" ? "end" : "middle"} height={period === "한 달" ? 66 : 35} tick={{ fontSize: 10, fill: "#718177" }} />
      <YAxis width={65} tickFormatter={value => value >= 10000 ? `${Math.round(value / 10000)}만` : value.toLocaleString("ko-KR")} tick={{ fontSize: 10, fill: "#718177" }} />
      <Tooltip content={<StaffTooltip period={period} />} />
      <Bar dataKey="sales" fill="#478a66" radius={[5, 5, 0, 0]} isAnimationActive={false} />
    </BarChart></ResponsiveContainer>
  </div></div>;
}

function StaffState({ loading, error, data }) {
  if (loading && !data) return <p className="staff-state" role="status">매장 정보를 불러오는 중입니다.</p>;
  if (error) return <p className="message-error" role="alert">{error}</p>;
  return null;
}

export function StaffDashboardPage({ data, loading, error, period, onNavigate }) {
  return <>
    <StaffTitle label="MY STORE" title="매장 대시보드" description="내 매장의 오늘 운영 현황을 확인하세요." />
    <StaffState loading={loading} error={error} data={data} />
    {data && <>
      <div className="staff-metrics">
        <div className="metric-card"><span className="metric-top">오늘 매출</span><strong>{won(data.today.sales)}</strong><span className="metric-foot">{data.today.date} 기준</span></div>
        <div className="metric-card"><span className="metric-top">오늘 주문</span><strong>{Number(data.today.orderCount).toLocaleString("ko-KR")}건</strong><span className="metric-foot">내 매장 주문</span></div>
        <div className="metric-card"><span className="metric-top">평균 주문 금액</span><strong>{won(data.today.averageOrder)}</strong><span className="metric-foot">오늘 매출 ÷ 주문 건수</span></div>
        <div className="metric-card"><span className="metric-top">영업 시간</span><strong>{data.store.hours}</strong><span className="metric-foot">{data.store.name}</span></div>
      </div>
      <div className="staff-dashboard-grid">
        <section className="panel"><div className="panel-head"><div><h2>매출 추이</h2><p>{period} 매출 흐름</p></div><button type="button" className="text-action" onClick={() => onNavigate("sales")}>자세히 보기 →</button></div><StaffRevenueChart data={data} period={period} /></section>
        <section className="panel"><div className="panel-head"><div><h2>최근 주문</h2><p>오늘 들어온 주문</p></div></div><StaffOrderList orders={data.recentOrders} /></section>
      </div>
    </>}
  </>;
}

function StaffOrderList({ orders }) {
  if (!orders.length) return <p className="staff-state">오늘 들어온 주문이 없습니다.</p>;
  return <div className="staff-order-list">{orders.map(order => <div key={order.id} className="staff-order-row">
    <div><strong>{order.menu}</strong><small>{new Date(order.orderedAt).toLocaleTimeString("ko-KR", { timeZone: "Asia/Seoul", hour: "2-digit", minute: "2-digit" })} · {order.quantity}개</small></div>
    <b>{won(order.amount)}</b>
  </div>)}</div>;
}

export function StaffSalesPage({ data, loading, error, period, setPeriod }) {
  const rows = period === "하루" ? data?.hourly || [] : data?.daily || [];
  const total = rows.reduce((sum, row) => sum + Number(row.sales), 0);
  const orders = rows.reduce((sum, row) => sum + Number(row.orderCount), 0);
  return <>
    <StaffTitle label="SALES" title="매출 현황" description="내 매장의 매출과 주문 흐름을 확인하세요.">
      <div className="periods" aria-label="매출 조회 기간">{["하루", "7일", "한 달"].map(item => <button type="button" key={item} className={period === item ? "selected" : ""} onClick={() => setPeriod(item)}>{item}</button>)}</div>
    </StaffTitle>
    <StaffState loading={loading} error={error} data={data} />
    {data && <><div className="staff-metrics staff-sales-metrics">
      <div className="metric-card"><span className="metric-top">선택 기간 매출</span><strong>{won(total)}</strong><span className="metric-foot">{data.from} ~ {data.to}</span></div>
      <div className="metric-card"><span className="metric-top">선택 기간 주문</span><strong>{orders.toLocaleString("ko-KR")}건</strong><span className="metric-foot">매출 기록 기준</span></div>
    </div><section className="panel"><div className="panel-head"><div><h2>{period} 매출 추이</h2><p>막대에 마우스를 올리면 매출과 주문 건수를 확인할 수 있습니다.</p></div></div><StaffRevenueChart data={data} period={period} /></section></>}
  </>;
}

export function StaffStorePage({ data, loading, error }) {
  return <>
    <StaffTitle label="STORE" title="매장 정보" description="내 매장의 기본 운영 정보를 확인하세요." />
    <StaffState loading={loading} error={error} data={data} />
    {data && <section className="panel staff-store-panel"><h2>{data.store.name}</h2><dl>
      <div><dt>주소</dt><dd>{data.store.address}</dd></div>
      <div><dt>영업 시간</dt><dd>{data.store.hours}</dd></div>
      <div><dt>매장 담당자</dt><dd>{data.store.manager}</dd></div>
    </dl></section>}
  </>;
}
