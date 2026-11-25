import { useExternalFactorsController } from "../controllers/useExternalFactorsController";

const valueText = value => value == null || value === "" ? "자료 없음" : Number(value).toLocaleString("ko-KR", {maximumFractionDigits:2});
const forecastWeatherExplanation = forecast => {
  const direction = forecast.direction === "HIGHER" ? "높을" : "낮을";
  if (!forecast.weatherApplied) return `남은 시간의 날씨 예보가 없어, 오늘 주문 흐름과 평소 매출을 비교하면 평소보다 ${direction} 가능성이 있습니다.`;
  const weather = forecast.weatherReason || "남은 시간의 날씨 예보를 확인했습니다.";
  const effect = Number(forecast.weatherAdjustmentPercent) < 0
    ? "날씨 때문에 남은 시간 매출을 보수적으로 보았습니다."
    : "날씨에 따른 매출 감소 요인은 크지 않게 보았습니다.";
  return `${weather} ${effect} 오늘 주문 흐름까지 반영하면 평소보다 ${direction} 가능성이 있습니다.`;
};
const indicatorSignal = item => {
  if (item.currentValue == null) return { label: "자료 확인 필요", tone: "muted" };
  if (item.name.includes("CCSI")) return Number(item.currentValue) >= 100 ? { label: "소비심리 양호", tone: "positive" } : { label: "소비심리 주의", tone: "caution" };
  if (item.name.includes("커피")) return { label: "판매가격 흐름", tone: "neutral" };
  return Number(item.currentValue) > 0 ? { label: "소비 증가", tone: "positive" } : Number(item.currentValue) < 0 ? { label: "소비 둔화", tone: "caution" } : { label: "소비 보합", tone: "neutral" };
};
function outlook(item) {
  if(item.currentValue == null) return item.message || "이 지표의 조회에 실패했습니다. 새로고침해 주세요.";
  const value=Number(item.currentValue), delta=item.change==null?null:Number(item.change);
  if(item.name.includes("CCSI")) return "CCSI가 100"+(value>=100?" 이상으로 장기 평균보다 낙관적입니다. 세트·디저트 추가 구매를 소규모로 시험하고 주문 수와 객단가가 함께 오르는지 확인하세요.":" 미만으로 소비심리가 조심스러운 수준입니다. 부담 낮은 메뉴 조합과 재방문 혜택을 유지하고 주문 건수 감소에 대비하세요.");
  if(item.name.includes("커피")) return delta==null?"전국 커피 판매가격의 지표입니다. 다음 발표와 비교해 가격 환경을 확인하세요.":delta>0?"커피 판매가격 지수가 상승했습니다. 매출액이 늘어도 판매량이 늘었다고 볼 수 없으므로 주문 건수를 함께 확인하세요. 가격 조정은 실제 매입원가와 마진을 확인한 뒤 판단하세요.":"커피 판매가격 지수가 안정 또는 하락했습니다. 일괄 가격 인상보다 메뉴 구성·추가 구매를 통해 객단가를 개선하는 방안을 검토하세요.";
  return value>0?"실질 민간소비가 전기보다 늘었습니다. 소비 회복이 매장 주문에도 나타나는지 확인하고 인기 품목부터 발주량을 조정하세요.":value<0?"실질 민간소비가 전기보다 줄었습니다. 향후 주문 감소 가능성에 대비해 신선 재료를 나눠 발주하고 재방문 고객을 관리하세요.":"실질 민간소비가 전기와 비슷합니다. 큰 폭의 매출 증가를 전제로 재고를 늘리기보다 실제 주문 추이를 기준으로 운영하세요.";
}
export default function ExternalFactorsPage() {
  const {data,state,error,refresh}=useExternalFactorsController();
  const forecast=data?.forecast, weather=data?.weather, indicators=data?.economy?.indicators||[];
  const hours=weather?.todayForecasts||[];
  return <>
    <div className="panel-head"><div><p>EXTERNAL FACTORS</p><h1>외부요인 · 매출 전망</h1><p>전체 매장의 오늘 매출 방향과 앞으로의 소비 흐름을 확인하세요.</p></div><button type="button" className="outline-action" onClick={refresh} disabled={state==="loading"||state==="refreshing"}>자료 새로고침</button></div>
    <section className="panel external-factor-toolbar"><strong>전체 매장 기준</strong>{data?.generatedAt&&<small>조회 {new Date(data.generatedAt).toLocaleString("ko-KR")}</small>}</section>
    {state==="loading"&&<section className="panel" role="status">기상청 예보와 최신 경제지표를 불러오고 있습니다.</section>}
    {error&&<section className="panel" role="alert"><p className="external-factor-unavailable">{error}</p></section>}
    {data&&<>
      <section className="panel external-sales-context"><div className="panel-head"><div><h2>오늘 매출은 평소보다?</h2><p>전체 매장 · {forecast?.date||data.todaySales?.date} · 23:00 마감 기준</p></div><span className="support-ai-badge">조건부 전망</span></div>
        {forecast?.ok?<><div className={"sales-direction-card " + (forecast.direction === "HIGHER" ? "is-higher" : "is-lower")}><span>평소 같은 요일과 비교</span><strong>{forecast.direction === "HIGHER" ? "높을 가능성" : "낮을 가능성"}</strong><p>{forecastWeatherExplanation(forecast)}</p></div><div className="sales-direction-facts"><div><strong>비교 기준</strong><span>{forecast.sampleRule} {forecast.sampleCount}일</span></div><div><strong>오늘 주문 반영</strong><span>{forecast.throughTime}까지</span></div><div><strong>예보 반영</strong><span>{forecast.weatherApplied ? "남은 영업시간 예보" : "오늘 예보 자료 없음"}</span></div></div></>:<p className="external-factor-unavailable">{forecast?.message||"전망을 계산할 매출 기록이 부족합니다."}</p>}
      </section>
      <section className="panel external-sales-context"><div className="panel-head"><div><h2>오늘 단기예보</h2><p>서울 대표 격자 · 기상청 예보</p></div></div>
        {!weather?.ok?<p className="external-factor-unavailable">{weather?.message||"단기예보 조회에 실패했습니다."}</p>:hours.length?<><div className="forecast-hour-grid">{hours.map(h=><article key={h.date+h.time}><small>{h.time.slice(0,2)}:{h.time.slice(2)}</small><strong>{h.temperatureC}°C</strong><span>{h.sky} · 강수 {h.rainProbability}%</span></article>)}</div><p className="external-factor-notice">최근 발표에 포함된 오늘 시간대 예보입니다. 관측 실황이나 하루 전체 평균을 의미하지 않습니다.</p></>:<p className="external-factor-unavailable">최근 발표에 오늘 시간대 예보가 없습니다. 주문 흐름 기준 예상만 표시합니다.</p>}
      </section>
      <section className="panel external-operating-panel">
        <div className="panel-head"><div><h2>앞으로의 매출 분석</h2><p>전국 경제지표가 보여주는 소비 흐름과 매장 운영 방향</p></div></div>
        <div className="economic-outlook-grid">{indicators.map(item => {
          const signal = indicatorSignal(item);
          return <article className="economic-signal-card" key={item.statCode + item.category}>
            <div className="economic-signal-heading"><h3>{item.name}</h3><span className={"economic-signal-badge is-" + signal.tone}>{signal.label}</span></div>
            <small className="economic-signal-date">최신 발표 · {item.period || "기준시점 확인 불가"}</small>
            <strong className="economic-signal-value">{valueText(item.currentValue)} <small>{item.unit || "지수"}</small></strong>
            <p className="economic-signal-change">{item.change == null ? "직전 비교값 없음" : "직전 자료 대비 " + (item.change > 0 ? "+" : "") + valueText(item.change) + (item.unit === "%" ? "%p" : "p")}</p>
            <div className="economic-signal-result"><strong>매출·운영 해석</strong><p>{outlook(item)}</p></div>
          </article>;
        })}</div>
        {!indicators.length && <p className="external-factor-unavailable">{data.economy?.message || "경제지표를 조회하지 못했습니다."}</p>}
        <p className="external-factor-notice">월간·분기 전국 지표를 이용한 방향성 분석입니다. 개별 매장의 미래 매출액이나 증가율을 확정하는 값은 아닙니다.</p>
      </section>
    </>}
  </>;
}
