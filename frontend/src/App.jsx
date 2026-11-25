import { useEffect, useRef, useState } from "react";
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { cafeInsightApi } from "./models/cafeInsightApi";
import { ensureDemoVisitDate, useSalesController } from "./controllers/useSalesController";
import { useNotificationController } from "./controllers/useNotificationController";
import { useAiSalesController } from "./controllers/useAiSalesController";
import { useExternalFactorsController } from "./controllers/useExternalFactorsController";

// 왼쪽 메뉴: 화면 이름, 실제 화면 키, 아이콘 순서로 적습니다.
const menuItems = [
  ["dashboard", "대시보드", "▦"],
  ["stores", "매장 관리", "⌂"],
  ["sales", "매출 분석·비교", "↗"],
  ["factors", "외부요인 분석", "☼"],
  ["ai", "AI 매출 분석", "✳"],
  ["messages", "메시지", "✉"],
  ["notifications", "알림", "🔔"],
];

const formatCurrency = (value) => `₩ ${Math.round(value).toLocaleString("ko-KR")}`;
const won = formatCurrency;
function formatStoreChange(store) {
  if (store.changeRate != null) {
    return `${Number(store.changeRate) > 0 ? "+" : ""}${store.changeRate}%`;
  }
  if (store.changeRateReason === "IN_PROGRESS") return "오늘 진행 중";
  if (store.changeRateReason === "INSUFFICIENT_HISTORY") return "비교 기간 자료 부족";
  if (store.changeRateReason === "NO_PREVIOUS_SALES") return "이전 매출 0원";
  return "비교 데이터 없음";
}
const DEMO_SESSION_KEY = "cafe-insight-demo-session";
const DEMO_ACCOUNT_KEY = "cafe-insight-demo-account";
const DEMO_PAGE_KEY = "cafe-insight-demo-page";

function readDemoStorage(key) {
  try { return window.sessionStorage.getItem(key); }
  catch { return null; }
}

function CoffeeLogo({ className = "coffee-logo" }) {
  return <span className={className} aria-hidden="true">
    <svg viewBox="0 0 32 32" focusable="false">
      <path className="coffee-steam" d="M11 10c-2-2 2-3 0-5M17 10c-2-2 2-3 0-5" />
      <path className="coffee-cup" d="M7 12h14v7a7 7 0 0 1-7 7 7 7 0 0 1-7-7v-7Z" />
      <path className="coffee-handle" d="M21 14h2.5a3.5 3.5 0 0 1 0 7H21" />
      <path className="coffee-saucer" d="M5 27h19" />
    </svg>
  </span>;
}

const storeChartScales = {
  all: { max: 450, color: "#426b5b", fill: "#dcebe3" },
  "독립문역 1호점": { color: "#3974b9", fill: "#dce9f7" },
  "망원시장점": { color: "#c67536", fill: "#f8e6d5" },
  "강남역점": { color: "#7b61a8", fill: "#e9e0f4" },
};
const individualChartMinimumMax = 200;

function PageTitle({ label, title, description, children }) {
  return <div className="title-row"><div><p className="eyebrow">{label}</p><h1>{title}</h1>{description && <p>{description}</p>}</div>{children}</div>;
}

function PeriodSelector({ period, setPeriod }) {
  return <div className="periods" aria-label="조회 기간">{["하루", "7일", "한 달"].map((item) => <button type="button" key={item} className={period === item ? "selected" : ""} onClick={() => setPeriod(item)}>{item}</button>)}</div>;
}

const useSalesData = useSalesController;

function RevenueChart({ selectedStore, setSelectedStore, period, setPeriod, data, state }) {
  const availableStores = data?.stores ?? [];
  const selected = availableStores.find(item => item.id === selectedStore);
  const nowParts = Object.fromEntries(new Intl.DateTimeFormat("en-GB", {
    timeZone: "Asia/Seoul", hour: "2-digit", minute: "2-digit", second: "2-digit", hourCycle: "h23",
  }).formatToParts(new Date()).map(part => [part.type, part.value]));
  const currentSeconds = Number(nowParts.hour) * 3600 + Number(nowParts.minute) * 60 + Number(nowParts.second);
  const liveBuckets = new Map();
  const liveOrderBuckets = new Map();
  const liveStoreTotals = new Map();
  (data?.liveTrend ?? []).forEach(row => {
    const [hour, minute, second = 0] = row.time.split(":").map(Number);
    const minutes = hour * 60 + minute;
    if (minutes < 7 * 60 || minutes >= 23 * 60 || hour * 3600 + minute * 60 + second > currentSeconds) return;
    const storeId = String(row.storeId);
    liveStoreTotals.set(storeId, (liveStoreTotals.get(storeId) ?? 0) + Number(row.sales || 0));
    if (selectedStore !== "all" && storeId !== selectedStore) return;
    const bucketMinute = Math.floor(minutes / 15) * 15;
    const label = `${String(Math.floor(bucketMinute / 60)).padStart(2, "0")}:${String(bucketMinute % 60).padStart(2, "0")}`;
    liveBuckets.set(label, (liveBuckets.get(label) ?? 0) + Number(row.sales || 0));
    liveOrderBuckets.set(label, (liveOrderBuckets.get(label) ?? 0) + Number(row.orderCount || 0));
  });
  const liveRows = [];
  let cumulativeSales = 0;
  let cumulativeOrders = 0;
  const currentBucket = Math.min(22 * 60 + 45, Math.floor(currentSeconds / (15 * 60)) * 15);
  for (let bucketMinute = 7 * 60; bucketMinute <= currentBucket; bucketMinute += 15) {
    const label = `${String(Math.floor(bucketMinute / 60)).padStart(2, "0")}:${String(bucketMinute % 60).padStart(2, "0")}`;
    cumulativeSales += liveBuckets.get(label) ?? 0;
    cumulativeOrders += liveOrderBuckets.get(label) ?? 0;
    liveRows.push({ label, sales: cumulativeSales, orderCount: cumulativeOrders });
  }

  const periodRows = (selectedStore === "all" ? (data?.daily ?? []) : (selected?.daily ?? []))
    .map(row => ({
      ...row,
      label: new Date(`${row.date}T00:00:00`).toLocaleDateString("ko-KR", { month: "numeric", day: "numeric" }),
    }));
  const isLive = period === "하루";
  const chartRows = isLive ? liveRows : periodRows;
  const chartData = chartRows.map(row => ({ ...row, chartValue: Number(row.sales || 0) / 10000 }));
  const chartValues = chartData.map(row => row.chartValue);
  const chartScale = storeChartScales[selected?.name ?? "all"] ?? storeChartScales.all;
  const individualObservedMax = isLive
    ? Math.max(0, ...liveStoreTotals.values()) / 10000
    : Math.max(0, ...availableStores.flatMap(store => (store.daily ?? []).map(row => Number(row.sales || 0) / 10000)));
  const observedMax = selectedStore === "all" ? Math.max(0, ...chartValues) : individualObservedMax;
  const minimumMax = selectedStore === "all" ? storeChartScales.all.max : individualChartMinimumMax;
  const max = isLive
    ? Math.max(10, Math.ceil(observedMax * 1.1 / 10) * 10)
    : Math.max(minimumMax, Math.ceil(observedMax * 1.1 / 10) * 10);
  const axisTicks = isLive
    ? chartData.filter(row => row.label.endsWith(":00")).map(row => row.label)
    : chartData.map(row => row.label);
  const chartMinWidth = isLive ? 800 : period === "한 달" ? Math.max(900, chartData.length * 46) : 560;
  const datesByLabel = new Map(periodRows.map(row => [row.label, row.date]));
  const filterStores = [{ id: "all", name: "전체 매장" }, ...availableStores];
  return <section className="panel" style={{ "--chart-color": chartScale.color, "--chart-fill": chartScale.fill }}>
    <div className="panel-head"><div><h2>매출 추이 {isLive && <span className="live-chart-badge"><i />실시간</span>}</h2></div><PeriodSelector period={period} setPeriod={setPeriod} /></div>
    <div className="chart-store-filter" aria-label="매장 선택">
      {filterStores.map(item => <button type="button" key={item.id} className={selectedStore === item.id ? "selected" : ""} onClick={() => setSelectedStore(item.id)}>{item.name}</button>)}
    </div>
    {state === "loading" && <p className="chart-message">데이터베이스에서 매출을 불러오는 중입니다.</p>}
    {state === "error" && <p className="chart-message">매출 정보를 불러오지 못했습니다. Spring Boot와 MySQL 연결을 확인하세요.</p>}
    {state === "ready" && !chartData.some(row => Number(row.sales) > 0) && <p className="chart-message">{isLive ? "오늘 저장된 주문이 없습니다. 첫 주문을 기다리는 중입니다." : "선택한 기간에 저장된 매출이 없습니다."}</p>}
    {state === "ready" && chartData.some(row => Number(row.sales) > 0) && <div className="chart bar-chart" role="img" aria-label={`${selected?.name ?? "전체 매장"} ${period} 누적 매출 막대그래프`}>
      <div className="chart-canvas" style={{ minWidth: chartMinWidth }}>
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={chartData} margin={{ top: 16, right: 12, left: 0, bottom: 2 }}>
          <CartesianGrid vertical={false} stroke="#edf0f5" />
          <XAxis dataKey="label" ticks={axisTicks} interval={0} tick={{ fill: "#8b93a1", fontSize: 10 }} tickLine={false} axisLine={{ stroke: "#e5e9ee" }} minTickGap={0} />
          <YAxis domain={[0, max]} allowDataOverflow tickFormatter={value => `${Number(value).toFixed(isLive ? 1 : 0)}만`} tick={{ fill: "#8b93a1", fontSize: 10 }} tickLine={false} axisLine={false} width={48} />
          <Tooltip
            content={({ active, payload }) => {
              const point = payload?.[0]?.payload;
              if (!active || !point) return null;
              const date = point.date ?? datesByLabel.get(point.label);
              const weekday = !isLive && date
                ? new Intl.DateTimeFormat("ko-KR", { timeZone: "UTC", weekday: "long" }).format(new Date(`${date}T00:00:00Z`))
                : "";
              const heading = isLive
                ? `${point.label} 구간까지 누적`
                : `${point.label}${weekday ? ` (${weekday})` : ""}`;
              return <div className="sales-chart-tooltip">
                <strong>{heading}</strong>
                <span>{isLive ? "누적 매출" : "매출"}<b>{formatCurrency(Number(point.sales || 0))}</b></span>
                <span>{isLive ? "누적 주문 건수" : "주문 건수"}<b>{Number(point.orderCount || 0).toLocaleString("ko-KR")}건</b></span>
              </div>;
            }}
          />
          <Bar dataKey="chartValue" name={isLive ? "누적 매출" : "매출"} fill="var(--chart-color, #426b5b)" radius={[4, 4, 0, 0]} maxBarSize={isLive ? 14 : 38} isAnimationActive animationDuration={300} />
        </BarChart>
      </ResponsiveContainer>
      </div>
    </div>}
  </section>;
}

function Dashboard({ period, setPeriod, selectedStore, setSelectedStore }) {
  const { data, state } = useSalesData(period);
  const storeRows = [...(data?.stores ?? [])].sort((a, b) => Number(b.totalSales) - Number(a.totalSales));
  const maxStoreSales = Math.max(1, ...storeRows.map(store => Number(store.totalSales)));
  return <>
    <PageTitle label="OVERVIEW" title="통합 대시보드" />
    <div className="metrics">
      <div className="metric-card"><div className="metric-top">전체 매출</div><strong>{state === "ready" ? formatCurrency(data.totalSales) : "불러오는 중"}</strong></div>
      <div className="metric-card"><div className="metric-top">주문 건수</div><strong>{state === "ready" ? `${Number(data.orderCount).toLocaleString("ko-KR")}건` : "불러오는 중"}</strong></div>
      <div className="metric-card"><div className="metric-top">평균 객단가</div><strong>{state === "ready" ? formatCurrency(data.averageOrderValue) : "불러오는 중"}</strong></div>
      <div className="metric-card"><div className="metric-top">관리 매장</div><strong>{state === "ready" ? `${data.stores.length}개` : "불러오는 중"}</strong></div>
    </div>
    <div className="dashboard-grid">
      <RevenueChart selectedStore={selectedStore} setSelectedStore={setSelectedStore} period={period} setPeriod={setPeriod} data={data} state={state} />
      <section className="panel store-panel"><div className="panel-head"><div><h2>매장별 매출 요약</h2></div></div><div className="store-list">
        {state === "error" && <p className="chart-message">매출 정보를 불러오지 못했습니다.</p>}
        {state === "ready" && storeRows.map((store, i) => <div className="store-row" key={store.id}><span className={`rank ${i === 0 ? "top" : ""}`}>{i + 1}</span><span className="store-name"><strong>{store.name}</strong><small>{store.region}</small></span><span className="store-bar"><i style={{ width: `${Number(store.totalSales) / maxStoreSales * 100}%` }} /></span><strong className="store-sales">{won(store.totalSales)}</strong><span className={`store-change ${store.changeRate == null ? "" : Number(store.changeRate) >= 0 ? "positive" : "negative"}`} title="오늘을 제외한 완료된 날짜와 직전 같은 길이 기간을 비교합니다.">{formatStoreChange(store)}</span></div>)}
        {state === "ready" && storeRows.length === 0 && <p className="chart-message">등록된 매장이 없습니다.</p>}
      </div></section>
    </div>
  </>;
}

// DB에 새로 저장된 주문을 주기적으로 읽어 보여 줍니다.
function LiveOrdersPanel() {
  const [orders, setOrders] = useState([]);
  const [stores, setStores] = useState([]);
  const [todayTotalSales, setTodayTotalSales] = useState(0);
  const [orderCount, setOrderCount] = useState(0);


  const [feedState, setFeedState] = useState("loading");
  useEffect(() => {
    let active = true;
    const load = () => ensureDemoVisitDate()
      .then(() => cafeInsightApi.getOrders())
      .then(response => { if (!response.ok) throw new Error("API unavailable"); return response.json(); })
      .then(payload => {
        if (!active) return;
        setOrders(Array.isArray(payload.orders) ? payload.orders : []);
        setStores(Array.isArray(payload.stores) ? payload.stores : []);
        setTodayTotalSales(Number(payload.todayTotalSales || 0));
        setOrderCount(Number(payload.orderCount || 0));


        setFeedState("ready");
      })
      .catch(() => { if (active) setFeedState("error"); });
    load();
    const timer = window.setInterval(load, 30000);
    return () => { active = false; window.clearInterval(timer); };
  }, []);
  const ordersByStore = new Map();
  for (const order of orders) {
    const key = String(order.storeId);
    if (!ordersByStore.has(key)) ordersByStore.set(key, []);
    ordersByStore.get(key).push(order);
  }
  return <section className="panel live-orders-panel">
    <div className="panel-head"><div><h2><span className="live-indicator"/>실시간 주문 시연</h2></div><span className="live-order-count">{orderCount.toLocaleString("ko-KR")}건</span></div>
    <div className="live-order-summary"><span>오늘 하루 전체 매출</span><strong>{formatCurrency(todayTotalSales)}</strong></div>
    {feedState === "loading" && <p className="live-orders-empty">데이터베이스에서 주문을 불러오는 중입니다.</p>}
    {feedState === "error" && <p className="live-orders-empty">주문 API에 연결할 수 없습니다. SALES_ORDERS 표와 Spring Boot 설정을 확인하세요.</p>}
    {feedState === "ready" && !orders.length && <p className="live-orders-empty">첫 주문이 저장되기를 기다리는 중입니다.</p>}
    {feedState === "ready" && !!stores.length && <div className="live-store-grid">{stores.map(store => {
      const storeOrders = ordersByStore.get(String(store.storeId)) || [];
      return <section className="live-store-card" key={store.storeId}>
        <div className="live-store-head"><div><h3>{store.storeName}</h3><small>오늘 주문 {Number(store.todayOrderCount || 0).toLocaleString("ko-KR")}건</small></div><strong>{formatCurrency(store.todaySales)}</strong></div>
        {storeOrders.length ? <div className="live-order-list">{storeOrders.map(order => <article className="live-order-row" key={order.orderId}>
          <div><strong>{new Date(order.orderedAt).toLocaleTimeString("ko-KR",{timeZone:"Asia/Seoul",hour:"2-digit",minute:"2-digit"})}</strong><small>{order.items.map(item => `${item.menu} ${item.quantity}`).join(" · ")}</small></div>
          <strong className="live-order-amount">{formatCurrency(order.totalAmount)}</strong>
          <span className="order-time-slot">{order.timeSlotCode} · {order.timeBand}</span>
        </article>)}</div> : <p className="live-store-empty">최근 주문이 없습니다.</p>}
      </section>;
    })}</div>}
  </section>;
}
function SalesPage({ period, setPeriod, selectedStore, setSelectedStore }) {
  const { data, state } = useSalesData(period);
  return <>
    <PageTitle label="SALES ANALYSIS" title="매출 분석·비교" />
    <RevenueChart selectedStore={selectedStore} setSelectedStore={setSelectedStore} period={period} setPeriod={setPeriod} data={data} state={state} />
    <LiveOrdersPanel />
    <section className="panel compare-panel"><div className="panel-head"><div><h2>매장별 매출 비교</h2></div></div>
      <div className="compare-head"><span>매장</span><span>매출 합계</span><span>평균(일)</span><span>위치</span><span>변화율</span></div>
      {state === "ready" && data.stores.map(store => <div className="compare-row" key={store.id}><span><strong>{store.name}</strong><small>매장 코드: ST-{String(store.id).padStart(3, "0")}</small></span><strong>{won(store.totalSales)}</strong><span>{won(store.averageDailySales)}</span><span>{store.region || "위치 미등록"}</span><em className={store.changeRate != null && Number(store.changeRate) < 0 ? "negative" : ""}>{formatStoreChange(store)}</em></div>)}
      {state === "ready" && <p className="compare-note">{period === "하루" ? "오늘은 매출이 진행 중이어서 변화율을 표시하지 않습니다." : "변화율은 오늘을 제외한 완료된 날짜와 직전 같은 길이 기간을 비교합니다. 이전 기간 기록이 부족하면 표시하지 않습니다."}</p>}
      {state === "loading" && <p className="chart-message">데이터베이스에서 매출을 불러오는 중입니다.</p>}
      {state === "error" && <p className="chart-message">매출 정보를 불러오지 못했습니다. Spring Boot와 MySQL을 확인하세요.</p>}
      {state === "ready" && data.stores.length === 0 && <p className="chart-message">등록된 매장이 없습니다.</p>}
    </section>
  </>;
}

const initialMessages = [
  { id: 1, name: "독립문역 1호점", subject: "주간 운영 현황 공유", body: "이번 주 시간대별 매출이 지난주보다 증가했습니다. 다음 주에도 인력 배치를 유지할 예정입니다.", time: "오늘 11:15", unread: true },
  { id: 2, name: "망원시장점", subject: "점심 시간대 행사 문의", body: "시장 방문객이 많은 시간대의 매출 향상을 위한 행사를 검토하고 싶습니다.", time: "어제 16:40", unread: true },
  { id: 3, name: "강남역점", subject: "이번 주 운영 보고", body: "유동 인구가 많은 역세권 상권 특성을 고려해 주중과 주말 매출을 비교했습니다.", time: "10월 23일", unread: false },
];
const branchInfo = [
  { id: "myeongdong", name: "독립문역 1호점", region: "서울특별시 종로구 통일로 247", areaType: "골목상권", code: "ST-001", status: "운영 중", manager: "김민수", hours: "07:00 ~ 23:00", lat: 37.5748, lon: 126.9578 },
  { id: "gangnam", name: "망원시장점", region: "서울특별시 마포구 월드컵로 74", areaType: "전통시장", code: "ST-002", status: "운영 중", manager: "이지현", hours: "07:00 ~ 23:00", lat: 37.5563, lon: 126.9103 },
  { id: "yeouido", name: "강남역점", region: "서울특별시 강남구 강남대로 지하 396", areaType: "발달상권", code: "ST-003", status: "운영 중", manager: "박서준", hours: "07:00 ~ 23:00", lat: 37.4979, lon: 127.0276 },
];
const defaultStoreNames = new Set(branchInfo.map(store => store.name));
function canDeleteStore(store) {
  return Boolean(store) && (store.deletable ?? !defaultStoreNames.has(store.name));
}
// React가 요청을 보낼 Spring Boot 서버 주소입니다. 기본값은 로컬 개발 주소입니다.
const KAKAO_MAP_KEY = (import.meta.env.VITE_KAKAO_MAP_KEY || "").trim();
function normalizeApiStore(store) { return { ...store, id: String(store.id) }; }

function fallbackStoreCoordinates(branch) {
  if (Number.isFinite(Number(branch.lat)) && Number.isFinite(Number(branch.lon))) {
    return [Number(branch.lat), Number(branch.lon)];
  }
  const knownLocations = {
    "독립문역 1호점": [37.5748, 126.9578],
    "망원시장점": [37.5563, 126.9103],
    "강남역점": [37.4979, 127.0276],
  };
  return knownLocations[branch.name] || null;
}

let kakaoMapsScriptPromise;
function loadKakaoMaps() {
  if (window.kakao?.maps?.Map) return Promise.resolve(window.kakao);
  if (!KAKAO_MAP_KEY) return Promise.reject(new Error("카카오 지도 JavaScript 키를 설정하세요."));
  if (!kakaoMapsScriptPromise) {
    kakaoMapsScriptPromise = new Promise((resolve, reject) => {
      const script = document.createElement("script");
      script.async = true;
      script.src = `https://dapi.kakao.com/v2/maps/sdk.js?appkey=${encodeURIComponent(KAKAO_MAP_KEY)}&autoload=false&libraries=services`;
      script.onload = () => {
        if (!window.kakao?.maps?.load) {
          reject(new Error("카카오 지도 초기화 함수를 찾을 수 없습니다. 카카오맵 API 사용 설정과 JavaScript 키를 확인하세요."));
          return;
        }
        window.kakao.maps.load(() => {
          if (window.kakao?.maps?.Map) resolve(window.kakao);
          else reject(new Error("카카오 지도 기능이 준비되지 않았습니다. 카카오맵 API 사용 설정과 JavaScript 키를 확인하세요."));
        });
      };
      script.onerror = () => reject(new Error("카카오 지도 SDK 스크립트를 불러오지 못했습니다. JavaScript 키와 허용 도메인, 인터넷 연결을 확인하세요."));
      document.head.appendChild(script);
    });
  }
  return kakaoMapsScriptPromise;
}

function StoreMap({ selected, onSelect, branches = branchInfo }) {
  const mapElement = useRef(null);
  const mapInstance = useRef(null);
  const mapOverlays = useRef([]);
  const [mapReady, setMapReady] = useState(false);
  const [mapError, setMapError] = useState("");

  useEffect(() => {
    let active = true;
    if (!KAKAO_MAP_KEY) return () => { active = false; };
    loadKakaoMaps().then(kakao => {
      if (!active || !mapElement.current) return;
      mapInstance.current = new kakao.maps.Map(mapElement.current, {
        center: new kakao.maps.LatLng(37.5665, 126.978),
        level: 8,
      });
      setMapReady(true);
      window.setTimeout(() => mapInstance.current?.relayout(), 0);
    }).catch(error => {
      if (active) setMapError(`${error.message} · Kakao Developers에 현재 접속 주소를 등록했는지 확인하세요.`);
    });
    return () => { active = false; mapInstance.current = null; };
  }, []);

  useEffect(() => {
    if (!mapReady || !mapInstance.current || !window.kakao) return;
    const kakao = window.kakao;
    const map = mapInstance.current;
    const Geocoder = kakao.maps.services?.Geocoder;
    const geocoder = Geocoder ? new Geocoder() : null;
    const bounds = new kakao.maps.LatLngBounds();
    let active = true;
    mapOverlays.current.forEach(({ marker, info }) => { marker.setMap(null); info.close(); });
    mapOverlays.current = [];
    let remaining = branches.length;
    let selectedPosition = null;
    let selectedInfo = null;
    let selectedMarker = null;
    if (!remaining) return undefined;

    const finish = () => {
      if (!active || remaining > 0) return;
      if (selectedPosition) {
        map.setCenter(selectedPosition);
        map.setLevel(4);
        selectedInfo?.open(map, selectedMarker);
      } else if (!bounds.isEmpty()) {
        map.setBounds(bounds);
      }
    };

    branches.forEach(branch => {
      const address = branch.region || branch.address || branch.name;
      const addMarker = (position, infoWindow) => {
        if (!active) return;
        bounds.extend(position);
        const marker = new kakao.maps.Marker({ map, position, title: branch.name });
        const info = infoWindow || new kakao.maps.InfoWindow({ content: `<div class="kakao-map-info">${String(branch.name).replace(/[&<>"']/g, char => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;" })[char])}</div>` });
        mapOverlays.current.push({ marker, info });
        kakao.maps.event.addListener(marker, "click", () => {
          onSelect?.(branch.id);
          info.open(map, marker);
        });
        if (String(selected) === String(branch.id)) {
          selectedPosition = position;
          selectedInfo = info;
          selectedMarker = marker;
        }
        remaining -= 1;
        finish();
      };

      if (!geocoder) {
        const coordinates = fallbackStoreCoordinates(branch);
        if (coordinates) {
          addMarker(new kakao.maps.LatLng(coordinates[0], coordinates[1]));
        } else {
          remaining -= 1;
          finish();
        }
        return;
      }

      geocoder.addressSearch(address, (result, status) => {
        if (!active) return;
        if (status === kakao.maps.services?.Status?.OK && result?.[0]) {
          const position = new kakao.maps.LatLng(Number(result[0].y), Number(result[0].x));
          addMarker(position);
          return;
        }
        const coordinates = fallbackStoreCoordinates(branch);
        if (coordinates) {
          addMarker(new kakao.maps.LatLng(coordinates[0], coordinates[1]));
        } else {
          remaining -= 1;
          finish();
        }
      });
    });
    return () => {
      active = false;
      mapOverlays.current.forEach(({ marker, info }) => { marker.setMap(null); info.close(); });
      mapOverlays.current = [];
    };
  }, [branches, mapReady, onSelect, selected]);

  const visibleMapError = mapError || (!KAKAO_MAP_KEY ? "카카오 JavaScript 키를 frontend/.env.local에 입력해 주세요." : "");
  return <section className="panel"><div className="panel-head"><div><h2>매장 위치 지도</h2></div></div>
    <div className="map-example kakao-map-frame">
      <div ref={mapElement} className="kakao-map-canvas" aria-label="카카오 지도 매장 위치" />
      {visibleMapError && <div className="kakao-map-message" role="status">{visibleMapError}</div>}
      {!visibleMapError && !mapReady && <div className="kakao-map-message" role="status">카카오 지도를 불러오는 중입니다.</div>}
    </div>
    <div className="map-legend">{branches.map(b => <button key={b.id} className={String(selected) === String(b.id) ? "selected" : ""} onClick={() => onSelect?.(b.id)} type="button">📍 {b.name}<small>{b.region || b.address || "주소 미등록"}</small></button>)}</div>
    
  </section>;
}
// 인터넷 연결이 없을 때도 브라우저 안에 남아 있던 매장 정보를 읽습니다.
function readSavedStores() {
  try {
    const savedText = typeof window === "undefined"
      ? null
      : window.localStorage.getItem("cafe-insight-stores");
    const savedStores = savedText ? JSON.parse(savedText) : null;
    return Array.isArray(savedStores)
      ? savedStores.map((store) => ({ ...store, hours: "07:00 ~ 23:00" }))
      : branchInfo;
  } catch {
    return branchInfo;
  }
}

function StoresPage() {
  // 화면에서 자주 바뀌는 값들을 기억합니다.
  const [branches, setBranches] = useState(readSavedStores);
  const [selectedId, setSelectedId] = useState(branches[0]?.id ?? "");
  const [saveLocation, setSaveLocation] = useState("checking");
  const [showAddForm, setShowAddForm] = useState(false);
  const [showDeleteForm, setShowDeleteForm] = useState(false);
  const [deleteId, setDeleteId] = useState("");
  const [form, setForm] = useState({
    name: "",
    region: "",
    manager: "",
    hours: "07:00 ~ 23:00",
  });

  // 매장 관리 화면이 열리면 먼저 Spring Boot 서버에서 최신 목록을 가져옵니다.
  useEffect(() => {
    let isPageOpen = true;

    cafeInsightApi.getStores()
      .then((response) => {
        if (!response.ok) throw new Error("서버에 연결할 수 없습니다.");
        return response.json();
      })
      .then((serverStores) => {
        if (!isPageOpen) return;

        const storeList = Array.isArray(serverStores)
          ? serverStores.map(normalizeApiStore)
          : [];
        setBranches(storeList);
        setSelectedId(storeList[0]?.id ?? "");
        setSaveLocation("mysql");
      })
      .catch(() => {
        // 서버가 아직 실행되지 않았다면 이 컴퓨터의 브라우저에 저장합니다.
        if (isPageOpen) setSaveLocation("local");
      });

    return () => {
      isPageOpen = false;
    };
  }, []);

  // DB 서버가 없을 때만 브라우저 저장소를 사용합니다.
  useEffect(() => {
    if (saveLocation !== "local") return;
    try {
      localStorage.setItem("cafe-insight-stores", JSON.stringify(branches));
    } catch {
      // 브라우저 저장 공간을 사용할 수 없어도 화면은 계속 표시합니다.
    }
  }, [branches, saveLocation]);

  const selectedStore = branches.find((store) => store.id === selectedId);
  const deletableBranches = branches.filter(canDeleteStore);

  // 등록 버튼을 누르면 서버가 켜져 있는지에 따라 저장 위치를 고릅니다.
  async function addStore(event) {
    event.preventDefault();

    const nextCodeNumber = Math.max(
      0,
      ...branches.map((store) => Number(String(store.code).replace(/\D/g, "")) || 0),
    ) + 1;
    const newStore = {
      id: `store-${Date.now()}`,
      name: form.name.trim(),
      region: form.region.trim(),
      code: `ST-${String(nextCodeNumber).padStart(3, "0")}`,
      status: "운영 중",
      deletable: true,
      manager: form.manager.trim(),
      hours: form.hours.trim(),
      x: 15 + ((branches.length * 19) % 70),
      y: 28 + ((branches.length * 17) % 58),
    };

    if (saveLocation === "mysql") {
      try {
        const response = await cafeInsightApi.createStore({
            name: newStore.name,
            region: newStore.region,
            areaType: "골목상권",
            manager: newStore.manager,
            hours: newStore.hours,
        });
        const savedStore = await response.json();
        if (!response.ok) throw new Error(savedStore.message || "매장을 저장하지 못했습니다.");

        const storeFromDatabase = normalizeApiStore(savedStore);
        setBranches((currentStores) => [...currentStores, storeFromDatabase]);
        setSelectedId(storeFromDatabase.id);
      } catch (error) {
        window.alert(error.message || "매장을 저장하지 못했습니다.");
        return;
      }
    } else {
      setBranches((currentStores) => [...currentStores, newStore]);
      setSelectedId(newStore.id);
    }

    setForm({ name: "", region: "", manager: "", hours: "07:00 ~ 23:00" });
    setShowAddForm(false);
  }

  // DB에서는 매출 기록을 남기기 위해 실제 행을 지우지 않고 '삭제됨'으로 표시합니다.
  async function deleteStore() {
    if (!canDeleteStore(branches.find(store => store.id === deleteId))) return;

    if (saveLocation === "mysql") {
      try {
        const response = await cafeInsightApi.deleteStore(deleteId);
        if (!response.ok) throw new Error(response.status === 403
          ? "기본 매장 3개는 삭제할 수 없습니다."
          : "매장을 삭제하지 못했습니다.");
      } catch (error) {
        window.alert(error.message || "매장을 삭제하지 못했습니다.");
        return;
      }
    }

    const remainingStores = branches.filter((store) => store.id !== deleteId);
    setBranches(remainingStores);
    if (selectedId === deleteId) setSelectedId(remainingStores[0]?.id ?? "");
    setShowDeleteForm(false);
    setDeleteId("");
  }

  const saveLocationLabel = {
    checking: "DB 확인 중",
    mysql: "MySQL 연결됨",
    local: "브라우저 저장",
  }[saveLocation];

  return (
    <>
      <PageTitle
        label="STORE MANAGEMENT"
        title="매장 관리"
        
      >
        <div className="store-management-actions">
          <span className={`db-status ${saveLocation}`}>{saveLocationLabel}</span>
          <button
            type="button"
            className="primary-action"
            onClick={() => setShowAddForm(true)}
            disabled={saveLocation === "checking"}
          >
            ＋ 매장 추가
          </button>
          <button
            type="button"
            className="outline-action danger-outline"
            onClick={() => {
              setDeleteId(canDeleteStore(selectedStore) ? selectedId : (deletableBranches[0]?.id ?? ""));
              setShowDeleteForm(true);
            }}
            disabled={!deletableBranches.length || saveLocation === "checking"}
          >
            매장 삭제
          </button>
        </div>
      </PageTitle>

      {saveLocation === "local" && (
        <p className="db-connection-note">
          MySQL 서버에 연결하지 못해 이 브라우저에 임시 저장합니다. 실행 방법은 <strong>README.md</strong>를 확인하세요.
        </p>
      )}

      <div className="store-summary-grid">
        {branches.map((store) => (
          <button
            type="button"
            key={store.id}
            onClick={() => setSelectedId(store.id)}
            className={`store-info-card ${store.id === selectedId ? "is-selected" : ""}`}
          >
            <span className="status-pill">● {store.status}</span>
            <strong>{store.name}</strong>
            <small>{store.region}</small>
            <span className="subtle-line">{store.code} · 관리자 {store.manager}</span>
          </button>
        ))}
      </div>

      {selectedStore ? (
        <div className="detail-grid">
          <section className="panel">
            <div className="panel-head">
              <div>
                <h2>매장 상세 정보</h2>
                <p>매장을 선택하여 정보를 확인하세요.</p>
              </div>
            </div>
            <div className="detail-list">
              {[
                ["매장명", selectedStore.name],
                ["매장 코드", selectedStore.code],
                ["위치", selectedStore.region],
                ["매장 관리자", selectedStore.manager],
                ["영업 시간", selectedStore.hours],
                ["운영 상태", selectedStore.status],
              ].map(([label, value]) => (
                <div key={label}><span>{label}</span><strong>{value}</strong></div>
              ))}
            </div>
          </section>
          <StoreMap selected={selectedId} onSelect={setSelectedId} branches={branches} />
        </div>
      ) : (
        <section className="panel empty-stores">
          <h2>등록된 매장이 없습니다.</h2>
          <p>매장 추가 버튼으로 매장 정보를 등록하세요.</p>
          <StoreMap selected={null} onSelect={() => {}} branches={branches} />
        </section>
      )}

      {showAddForm && (
        <div className="store-modal-backdrop" role="presentation" onMouseDown={(event) => {
          if (event.target === event.currentTarget) setShowAddForm(false);
        }}>
          <section className="store-modal panel" role="dialog" aria-modal="true" aria-labelledby="add-store-title">
            <div className="panel-head">
              <div><h2 id="add-store-title">매장 정보 입력</h2><p>매장 코드는 등록할 때 자동으로 만들어집니다.</p></div>
              <button type="button" className="modal-close" onClick={() => setShowAddForm(false)} aria-label="닫기">×</button>
            </div>
            <form className="store-form" onSubmit={addStore}>
              <label>매장명<input required value={form.name} onChange={(event) => setForm({ ...form, name: event.target.value })} placeholder="예: 홍대입구점" /></label>
              <label>주소·위치<input required value={form.region} onChange={(event) => setForm({ ...form, region: event.target.value })} placeholder="예: 서울 마포구 서교동" /></label>
              <label>매장 관리자<input required value={form.manager} onChange={(event) => setForm({ ...form, manager: event.target.value })} placeholder="담당자 이름" /></label>
              <label>영업 시간<input required value={form.hours} readOnly aria-readonly="true" /></label>
              <div className="store-form-actions">
                <button type="button" className="outline-action" onClick={() => setShowAddForm(false)}>취소</button>
                <button type="submit" className="primary-action">매장 등록</button>
              </div>
            </form>
          </section>
        </div>
      )}

      {showDeleteForm && (
        <div className="store-modal-backdrop" role="presentation" onMouseDown={(event) => {
          if (event.target === event.currentTarget) setShowDeleteForm(false);
        }}>
          <section className="store-modal panel" role="dialog" aria-modal="true" aria-labelledby="delete-store-title">
            <div className="panel-head">
              <div><h2 id="delete-store-title">삭제할 매장 선택</h2><p>DB에서는 매출 이력을 남기고 목록에서만 숨깁니다.</p></div>
              <button type="button" className="modal-close" onClick={() => setShowDeleteForm(false)} aria-label="닫기">×</button>
            </div>
            <div className="delete-store-options">
              {branches.map((store) => (
                <label key={store.id} className={`${deleteId === store.id ? "selected" : ""} ${canDeleteStore(store) ? "" : "protected"}`}>
                  <input type="radio" name="delete-store" value={store.id} checked={deleteId === store.id} disabled={!canDeleteStore(store)} onChange={() => setDeleteId(store.id)} />
                  <span><strong>{store.name}</strong><small>{canDeleteStore(store) ? `${store.region} · ${store.code}` : "기본 매장 · 삭제할 수 없음"}</small></span>
                </label>
              ))}
            </div>
            <div className="store-form-actions">
              <button type="button" className="outline-action" onClick={() => setShowDeleteForm(false)}>취소</button>
              <button type="button" className="danger-action" onClick={deleteStore} disabled={!canDeleteStore(branches.find(store => store.id === deleteId))}>선택한 매장 삭제</button>
            </div>
          </section>
        </div>
      )}
    </>
  );
}
function DashboardExtras({ notifications, unreadCount, onRead, goTo }) {
 const recent=notifications.slice(0,3);const unread=unreadCount;
 return <div className="detail-grid dashboard-extras"><StoreMap selected={null} onSelect={()=>goTo("stores")}/><section className="panel"><div className="panel-head"><div><h2>최근 알림 {unread>0&&<span className="notice-count-inline">{unread}</span>}</h2><p>새로운 매출 및 매장 소식</p></div><button className="text-action" type="button" onClick={()=>goTo("notifications")}>전체 보기 →</button></div><div className="notification-list">{recent.map(n=><button type="button" className={`notification-item ${n.read?"is-read":""}`} key={n.id} onClick={()=>onRead(n.id)}><span className="notice-dot"/ ><span><strong>{n.title}</strong><small>{n.detail}</small><em>{n.time}</em></span></button>)}</div></section></div>;
}
function FactorsPage() {
  const { storeId, setStoreId, stores, data, state, error, refresh } = useExternalFactorsController();
  const { data: salesData, state: salesState } = useSalesData("하루");
  const selectedStore = stores.find(store => String(store.id) === storeId);
  const selectedSales = storeId === "all"
    ? { totalSales: salesData?.totalSales, orderCount: salesData?.orderCount }
    : salesData?.stores?.find(store => String(store.id) === storeId);
  const weather = data?.weather;
  const economy = data?.economy;
  const forecasts = weather?.forecasts ?? [];
  const indicators = economy?.indicators ?? [];
  const insights = data?.insights ?? [];
  const formatForecastTime = item => `${item.date?.slice(4, 6)}/${item.date?.slice(6, 8)} ${item.time?.slice(0, 2)}:${item.time?.slice(2, 4)}`;

  return <>
    <PageTitle label="EXTERNAL FACTORS" title="외부요인 분석" description="기상청 예보와 한국은행 경제지표를 오늘 매출과 함께 확인합니다.">
      <button type="button" className="outline-action" onClick={refresh} disabled={state === "loading" || state === "refreshing"}>
        {state === "refreshing" ? "자료 갱신 중..." : "자료 새로고침"}
      </button>
    </PageTitle>
    <section className="panel external-factor-toolbar">
      <label htmlFor="external-factor-store">분석 매장</label>
      <select id="external-factor-store" value={storeId} onChange={event => setStoreId(event.target.value)}>
        <option value="all">전체 매장</option>
        {stores.map(store => <option key={store.id} value={store.id}>{store.name}</option>)}
      </select>
      <span>{selectedStore?.region || "매장 주변 지역"}</span>
      {data?.generatedAt && <small>자료 확인 시각 {new Date(data.generatedAt).toLocaleString("ko-KR")}</small>}
    </section>
    {state === "loading" && <section className="panel"><p className="ai-sales-message" role="status">기상청·한국은행 자료를 불러오는 중입니다.</p></section>}
    {state === "error" && <section className="panel"><p className="ai-sales-message is-error" role="alert">{error}</p><p className="page-note">백엔드 서버와 KMA_SERVICE_KEY, BOK_ECOS_API_KEY 설정을 확인하세요.</p></section>}
    {data && <>
      <div className="external-factor-grid">
        <section className="panel external-factor-panel">
          <div className="external-panel-heading"><div><span className="status-pill">{weather?.ok ? "기상청 연결" : "기상청 자료 없음"}</span><h2>서울 단기예보</h2><p>{weather?.grid?.label || "기상청 격자 예보"} · 발표 {weather?.baseDate || "—"} {weather?.baseTime || ""}{weather?.fetchedAt ? ` · 조회 ${new Date(weather.fetchedAt).toLocaleTimeString("ko-KR")}` : ""}</p></div><span className="external-factor-icon">☁</span></div>
          {!weather?.ok && <p className="external-factor-unavailable" role="status">{weather?.message || "기상 자료를 불러오지 못했습니다."}</p>}
          {weather?.ok && <>
            {forecasts[0] && <div className="external-weather-current"><strong>{forecasts[0].temperatureC || "—"}°</strong><span>{forecasts[0].sky} · {forecasts[0].precipitationType}</span><small>첫 예보 {formatForecastTime(forecasts[0])}</small></div>}
            <div className="external-weather-facts"><span>강수 확률 <strong>{forecasts[0]?.rainProbability || "—"}%</strong></span><span>강수량 <strong>{forecasts[0]?.precipitationMm || "—"}</strong></span><span>습도 <strong>{forecasts[0]?.humidity || "—"}%</strong></span><span>풍속 <strong>{forecasts[0]?.windSpeed || "—"} m/s</strong></span></div>
            <h3>다음 예보 시간</h3>
            <div className="external-forecast-list">{forecasts.map(item => <div className="external-forecast-item" key={`${item.date}-${item.time}`}><small>{formatForecastTime(item)}</small><strong>{item.temperatureC || "—"}°C</strong><span>{item.sky}</span><small>비 {item.rainProbability || "—"}%</small></div>)}</div>
          </>}
        </section>
        <section className="panel external-factor-panel">
          <div className="external-panel-heading"><div><span className="status-pill">{economy?.ok ? "한국은행 연결" : "경제지표 자료 없음"}</span><h2>경제지표</h2><p>ECOS 주요 경제지표 조회 결과{economy?.fetchedAt ? ` · 조회 ${new Date(economy.fetchedAt).toLocaleTimeString("ko-KR")}` : ""}</p></div><span className="external-factor-icon">₩</span></div>
          {!economy?.ok && <p className="external-factor-unavailable" role="status">{economy?.message || "한국은행 지표를 불러오지 못했습니다."}</p>}
          {economy?.ok && <>
            <div className="external-indicator-list">{indicators.map((item, index) => <article className="external-indicator" key={`${item.name}-${index}`}><div><strong>{item.name}</strong><small>{item.category}</small></div><span>{item.value} <small>{item.unit}</small></span><em>{item.period}</em></article>)}</div>
            {!indicators.length && <p className="external-factor-unavailable">조회된 경제지표가 없습니다.</p>}
          </>}
        </section>
      </div>
      <section className="panel external-factor-panel external-sales-context">
        <div className="panel-head"><div><h2>{storeId === "all" ? "오늘 전체 매출" : `${selectedStore?.name || "선택 매장"} 오늘 매출`}</h2><p>외부 자료와 매출을 나란히 확인합니다. 이 화면은 인과관계를 단정하지 않습니다.</p></div><span className="support-ai-badge">DB · {salesData?.to || "오늘"}</span></div>
        {salesState === "loading" && <p className="ai-sales-message" role="status">오늘 매출을 불러오는 중입니다.</p>}
        {salesState === "error" && <p className="ai-sales-message is-error" role="alert">오늘 매출을 불러오지 못했습니다.</p>}
        {salesState === "ready" && <div className="external-sales-values"><div><small>오늘 매출</small><strong>{won(selectedSales?.totalSales || 0)}</strong></div><div><small>주문 건수</small><strong>{Number(selectedSales?.orderCount || 0).toLocaleString("ko-KR")}건</strong></div></div>}
      </section>
      <section className="panel external-factor-panel">
        <div className="panel-head"><div><h2>확인된 자료를 바탕으로 볼 점</h2><p>운영 점검용 참고이며 매출 원인 분석이나 예측값은 아닙니다.</p></div></div>
        <ul className="external-insight-list">{insights.map((item, index) => <li key={index}>{item}</li>)}</ul>
        <p className="external-factor-notice">{data.notice}</p>
      </section>
    </>}
  </>;
}
function AiPage() {
  const {
    data, state, storeId, selectStore, question, setQuestion, analysis,
    followUpAnswers, followUpError, followUpBusy, error, busy,
    stores, selected, orderCount, askFollowUp,
  } = useAiSalesController();

  return <>
    <PageTitle label="AI INSIGHTS" title="AI 매출 분석" description="실제 데이터베이스의 오늘 매출을 AI가 분석합니다." />
    <section className="panel ai-sales-panel">
      <div className="panel-head"><div><h2>분석 대상</h2><p>매장을 선택하면 오늘 매출을 자동으로 분석합니다.</p></div></div>
      <div className="ai-sales-toolbar">
        <label>매장 <select value={storeId} onChange={event => selectStore(event.target.value)} disabled={busy || followUpBusy}>
          <option value="all">전체 매장</option>
          {stores.map(store => <option key={store.id} value={store.id}>{store.name}</option>)}
        </select></label>
      </div>
      {state === "loading" && <p className="ai-sales-message" role="status">매출 데이터를 불러오는 중입니다.</p>}
      {state === "error" && <p className="ai-sales-message is-error" role="alert">매출 데이터를 불러오지 못했습니다. 서버 연결을 확인하세요.</p>}
      {state === "ready" && <p className="ai-sales-range">분석 날짜 {data.to} · {storeId === "all" ? "전체 매장" : selected?.name}</p>}
      {busy && <p className="ai-sales-message" role="status">오늘 매출 자료를 바탕으로 AI가 분석하고 있습니다.</p>}
      {state === "ready" && orderCount === 0 && <p className="ai-sales-message">오늘 확인되는 주문 매출이 없어 분석할 자료가 없습니다.</p>}
      {error && <p className="ai-sales-message is-error" role="alert">{error}</p>}
      {analysis && <div className="ai-sales-answer ai-sales-today-answer" aria-live="polite"><div><strong>오늘의 AI 매출 분석</strong><small>{analysis.time} · {analysis.model}</small></div><p>{analysis.answer}</p></div>}
    </section>
    <section className="panel ai-sales-panel">
      <div className="panel-head"><div><h2>추가 질문</h2><p>질문과 답변은 위의 오늘 매출 분석을 유지한 채 아래에 쌓입니다.</p></div><span className="support-ai-badge">Groq AI</span></div>
      <form className="ai-sales-form" onSubmit={askFollowUp}>
        <label htmlFor="ai-sales-question">추가 질문</label>
        <textarea id="ai-sales-question" value={question} onChange={event => setQuestion(event.target.value)} maxLength={500} placeholder="예: 오늘 매출이 가장 많이 발생한 시간대와 운영 제안을 알려줘" />
        <button type="submit" className="primary-action" disabled={busy || followUpBusy || state !== "ready" || orderCount === 0 || !question.trim()}>{followUpBusy ? "답변을 준비하는 중..." : "질문 답변 받기"}</button>
      </form>
      {followUpError && <p className="ai-sales-message is-error" role="alert">{followUpError}</p>}
      {followUpAnswers.map((item, index) => <article className="ai-sales-answer ai-followup-answer" key={`${item.time}-${index}`} aria-live="polite">
        <div><strong>추가 질문 답변 {index + 1}</strong><small>{item.time} · {item.model}</small></div>
        <p><strong>질문:</strong> {item.question}</p>
        <p><strong>답변:</strong><br />{item.answer}</p>
      </article>)}
    </section>
  </>;
}
function MessagesPage(){const [messages,setMessages]=useState(initialMessages);const [selected,setSelected]=useState(1);const [reply,setReply]=useState("");const [sent,setSent]=useState([]);const current=messages.find(m=>m.id===selected);function selectMessage(id){setSelected(id);setMessages(prev=>prev.map(m=>m.id===id?{...m,unread:false}:m));setReply("");}
 return <><PageTitle label="MESSAGES" title="메시지" description="매장 담당자에게 받은 메시지를 확인합니다."/><div className="message-layout"><section className="panel"><h2>받은 메시지</h2><div className="message-items">{messages.map(m=><button type="button" key={m.id} className={`message-preview ${selected===m.id?"selected":""}`} onClick={()=>selectMessage(m.id)}><span><strong>{m.name}</strong>{m.unread&&<i className="unread-dot"/>}</span><small>{m.subject}</small><em>{m.time}</em></button>)}</div></section><section className="panel message-detail"><span className="status-pill">매장 메시지</span><h2>{current.subject}</h2><p className="muted">{current.name} · {current.time}</p><div className="message-body">{current.body}</div>{sent.filter(x=>x.id===selected).map((x,i)=><div className="sample-reply" key={i}><strong>내 답장 (화면 예시)</strong><p>{x.text}</p></div>)}<form className="ai-question-form" onSubmit={e=>{e.preventDefault();if(reply.trim()){setSent(s=>[...s,{id:selected,text:reply.trim()}]);setReply("");}}}><input aria-label="메시지 답장" value={reply} onChange={e=>setReply(e.target.value)} placeholder="답장 내용을 입력하세요"/><button type="submit">답장</button></form><p className="page-note">답장은 화면에서만 표시되며 서버로 전송되지 않습니다.</p></section></div></>;
}
const supportFaqs = [
  ["오늘 매출은 어디에서 확인할 수 있나요?", "대시보드 또는 매출 분석·비교에서 ‘하루’를 선택하면 오늘 매출과 주문 흐름을 확인할 수 있습니다."],
  ["지난 7일이나 한 달 매출도 볼 수 있나요?", "매출 그래프 위의 기간 선택에서 ‘7일’ 또는 ‘한 달’을 선택하세요. 오늘을 포함한 해당 기간의 날짜별 매출을 확인할 수 있습니다."],
  ["특정 매장 매출만 보려면 어떻게 하나요?", "매출 그래프 위의 매장 선택에서 확인하려는 지점을 누르면 해당 매장 데이터만 표시됩니다."],
  ["매출 변화율은 어떤 기간을 비교하나요?", "선택한 기간의 완료된 날짜 매출을 직전 같은 길이의 기간과 비교합니다. 오늘 매출은 아직 집계 중이므로 변화율 계산에서 제외됩니다."],
  ["매출이나 운영에 대해 추가로 물어보려면 어떻게 하나요?", "아래 AI 질문 칸에 궁금한 내용을 입력하면 최근 매출 자료를 바탕으로 답변을 받을 수 있습니다."],
];
function ContactPage(){
  const [question,setQuestion]=useState("");const [answer,setAnswer]=useState("");const [error,setError]=useState("");const [busy,setBusy]=useState(false);
  async function askAi(event){event.preventDefault();const text=question.trim();if(!text||busy)return;setBusy(true);setAnswer("");setError("");try{const response=await cafeInsightApi.askGroq(text);const result=await response.json().catch(()=>null);if(!response.ok||!result?.ok)throw new Error(result?.message||"AI 답변을 받지 못했습니다. 서버 연결을 확인하세요.");setAnswer(result.answer||"");}catch(cause){setError(cause.message||"AI 문의를 보내지 못했습니다.");}finally{setBusy(false);}}
  return <><PageTitle label="SUPPORT" title="문의하기" description="자주 묻는 질문을 확인하거나 AI에게 직접 질문해 보세요."/><section className="panel support-faq"><div className="panel-head"><div><h2>자주 묻는 질문</h2><p>서비스 사용과 매출 데이터에 관한 안내입니다.</p></div></div><div className="faq-list">{supportFaqs.map(([q,a])=><details className="faq-item" key={q}><summary>{q}<span aria-hidden="true">⌄</span></summary><p>{a}</p></details>)}</div></section><section className="panel support-ai"><div className="panel-head"><div><h2>AI에게 질문하기</h2><p>서비스나 매출에 관해 궁금한 내용을 입력하세요.</p></div><span className="support-ai-badge">Groq AI</span></div><form className="support-question-form" onSubmit={askAi}><label htmlFor="support-question">질문</label><textarea id="support-question" value={question} onChange={event=>setQuestion(event.target.value)} maxLength={500} placeholder="예: 매출 변화율은 어떤 방식으로 계산되나요?"/><div className="support-question-actions"><small>{question.length}/500</small><button type="submit" className="primary-action" disabled={busy||!question.trim()}>{busy?"답변을 준비하고 있어요…":"질문하기"}</button></div></form>{error&&<p className="support-error" role="alert">{error}</p>}{answer&&<div className="support-answer" aria-live="polite"><strong>AI 답변</strong><p>{answer}</p></div>}</section></>;
}
function NotificationsPage({notifications,unreadCount,error,onRead,onReadAll}){return <><PageTitle label="NOTIFICATIONS" title="알림" description="07:00~23:00 주문의 한 시간 매출 변동을 확인합니다."><button type="button" className="outline-action" onClick={onReadAll} disabled={!unreadCount}>모두 읽음 처리</button></PageTitle><section className="panel"><div className="panel-head"><div><h2>전체 알림</h2><p>읽지 않은 알림 {unreadCount}개 · 최근 {notifications.length}개</p></div></div>{error&&<p className="live-orders-empty">{error}</p>}{!error&&!notifications.length&&<p className="live-orders-empty">아직 생성된 매출 알림이 없습니다.</p>}<div className="notification-list">{notifications.map(n=><button type="button" key={n.id} onClick={()=>onRead(n.id)} className={`notification-item ${n.read?"is-read":""}`}><span className="notice-dot"/><span><span className="notification-tag">{n.type}</span><strong>{n.title}</strong><small>{n.detail}</small><em>{n.time} · {n.read?"읽음":"읽지 않음 (클릭하여 읽기)"}</em></span></button>)}</div></section></>}

function LoginPage({ onLogin }) {
  const [account, setAccount] = useState("manager@cafeinsight.kr");
  const [password, setPassword] = useState("demo1234");

  function handleSubmit(event) {
    event.preventDefault();
    onLogin(account.trim() || "매장 관리자");
  }

  return <main className="login-page">
    <section className="login-card" aria-labelledby="login-title">
      <div className="login-brand"><CoffeeLogo /><span>Cafe Insight</span></div>
      <p className="login-eyebrow">STORE MANAGEMENT</p>
      <h1 id="login-title">다시 만나 반가워요</h1>
      <p className="login-description">로그인하고 매장 운영 현황을 확인하세요.</p>
      <form className="login-form" onSubmit={handleSubmit}>
        <label htmlFor="login-account">이메일</label>
        <input id="login-account" type="email" autoComplete="username" value={account} onChange={event => setAccount(event.target.value)} required />
        <label htmlFor="login-password">비밀번호</label>
        <input id="login-password" type="password" autoComplete="current-password" value={password} onChange={event => setPassword(event.target.value)} required />
        <button type="submit">로그인</button>
      </form>
      <div className="demo-login-note"><span aria-hidden="true">ⓘ</span><p><strong>시연용 로그인</strong><br />입력한 내용은 인증 서버로 전송되지 않습니다.</p></div>
      <p className="login-footer">매장 매출과 운영을 한 곳에서, Cafe Insight</p>
    </section>
  </main>;
}

export default function App() {
  const [isLoggedIn, setIsLoggedIn] = useState(() => readDemoStorage(DEMO_SESSION_KEY) === "active");
  const [loginAccount, setLoginAccount] = useState(() => readDemoStorage(DEMO_ACCOUNT_KEY) || "manager@cafeinsight.kr");
  function logInDemoSession(account) {
    const savedAccount = account.trim() || "매장 관리자";
    setLoginAccount(savedAccount);
    setIsLoggedIn(true);
    try {
      window.sessionStorage.setItem(DEMO_SESSION_KEY, "active");
      window.sessionStorage.setItem(DEMO_ACCOUNT_KEY, savedAccount);
    } catch { /* 브라우저 저장소를 사용할 수 없어도 로그인 화면은 계속 동작합니다. */ }
  }
  function logOutDemoSession() {
    try {
      window.sessionStorage.removeItem(DEMO_SESSION_KEY);
      window.sessionStorage.removeItem(DEMO_ACCOUNT_KEY);
      window.sessionStorage.removeItem(DEMO_PAGE_KEY);
    } catch { /* 브라우저 저장소를 사용할 수 없어도 로그아웃은 계속합니다. */ }
    setActivePage("dashboard");
    setIsLoggedIn(false);
  }
  const [activePage, setActivePage] = useState(() => {
    const savedPage = readDemoStorage(DEMO_PAGE_KEY);
    return menuItems.some(([id]) => id === savedPage) || savedPage === "contact" ? savedPage : "dashboard";
  });
  useEffect(() => {
    if (!isLoggedIn) return;
    try { window.sessionStorage.setItem(DEMO_PAGE_KEY, activePage); } catch { /* 저장소가 차단되면 현재 화면만 유지합니다. */ }
  }, [activePage, isLoggedIn]);
  const [period, setPeriod] = useState("7일");
  const [selectedStore, setSelectedStore] = useState("all");
  const { notifications, unreadCount, notificationError, newAlert, setNewAlert, markRead, markAllRead } = useNotificationController(isLoggedIn);
  const activeLabel = menuItems.find(([id]) => id === activePage)?.[1] || (activePage === "contact" ? "문의하기" : "대시보드");
  if (!isLoggedIn) return <LoginPage onLogin={logInDemoSession} />;
  return <div className="app-shell">
    {newAlert && <button type="button" className="notification-toast" role="status" aria-live="polite" onClick={() => { setNewAlert(null); setActivePage("notifications"); }}>
      <strong>{newAlert.title}</strong><span>{newAlert.detail}</span><small>알림 보기 →</small>
    </button>}
    <aside className="sidebar">
      <div className="brand"><CoffeeLogo /><span>Cafe Insight</span></div>
      <div className="nav-caption">WORKSPACE</div>
      <nav className="nav-list" aria-label="주 메뉴">{menuItems.map(([id, label, icon]) => <button type="button" key={id} className={`nav-item ${activePage === id ? "active" : ""}`} onClick={() => setActivePage(id)}><span aria-hidden="true">{icon}</span>{label}{id === "notifications" && unreadCount > 0 && <b className="notification-badge">{unreadCount}</b>}</button>)}</nav>
      <div className="sidebar-bottom"><div className="help-card"><div className="help-icon">?</div><strong>도움이 필요하신가요?</strong><p>서비스 이용에 궁금한 점이 있다면 확인해 보세요.</p><button type="button" onClick={() => setActivePage("contact")}>문의하기 →</button></div><div className="profile"><span className="avatar">관</span><span><strong>매장 관리자</strong><small>{loginAccount}</small></span><button type="button" className="logout-button" onClick={logOutDemoSession}>로그아웃</button></div></div>
    </aside>
    <main><header className="topbar"><div className="mobile-brand"><CoffeeLogo className="coffee-logo coffee-logo-small" /><span>Cafe Insight</span></div><div className="top-actions"><span>{activeLabel}</span><i /><button type="button" className="icon-button notification-trigger" aria-label={`알림 ${unreadCount}개`} onClick={() => setActivePage("notifications")}>🔔{unreadCount > 0 && <span className="notification-badge">{unreadCount}</span>}</button><span className="top-avatar">관</span><button type="button" className="top-logout-button" onClick={logOutDemoSession}>로그아웃</button></div></header>
      <div className="content">
        {activePage === "dashboard" && <><Dashboard period={period} setPeriod={setPeriod} selectedStore={selectedStore} setSelectedStore={setSelectedStore}/><DashboardExtras notifications={notifications} unreadCount={unreadCount} onRead={markRead} goTo={setActivePage}/></>}
        {activePage === "sales" && <SalesPage period={period} setPeriod={setPeriod} selectedStore={selectedStore} setSelectedStore={setSelectedStore}/>}
        {activePage === "stores" && <StoresPage/>}
        {activePage === "factors" && <FactorsPage/>}
        {activePage === "ai" && <AiPage/>}
        {activePage === "messages" && <MessagesPage/>}
        {activePage === "contact" && <ContactPage/>}
        {activePage === "notifications" && <NotificationsPage notifications={notifications} unreadCount={unreadCount} error={notificationError} onRead={markRead} onReadAll={markAllRead}/>}
      </div>
    </main>
  </div>;
}


