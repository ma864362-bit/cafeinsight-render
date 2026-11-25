import { useExternalFactorsController } from "../controllers/useExternalFactorsController";

const amount = value => value == null ? "—" : Number(value).toLocaleString("ko-KR", {maximumFractionDigits:0}) + "원";
const valueText = value => value == null || value === "" ? "자료 없음" : Number(value).toLocaleString("ko-KR", {maximumFractionDigits:2});
function outlook(item) {
  if(item.currentValue == null) return item.message || "이 지표의 조회에 실패했습니다. 새로고침해 주세요.";
  const value=Number(item.currentValue), delta=item.change==null?null:Number(item.change);
  if(item.name.includes("CCSI")) return "CCSI가 100"+(value>=100?" 이상으로 장기 평균보다 낙관적입니다. 세트·디저트 추가 구매를 소규모로 시험하고 주문 수와 객단가가 함께 오르는지 확인하세요.":" 미만으로 소비심리가 조심스러운 수준입니다. 부담 낮은 메뉴 조합과 재방문 혜택을 유지하고 주문 건수 감소에 대비하세요.");
  if(item.name.includes("커피")) return delta==null?"전국 커피 판매가격의 지표입니다. 다음 발표와 비교해 가격 환경을 확인하세요.":delta>0?"커피 판매가격 지수가 상승했습니다. 매출액이 늘어도 판매량이 늘었다고 볼 수 없으므로 주문 건수를 함께 확인하세요. 가격 조정은 실제 매입원가와 마진을 확인한 뒤 판단하세요.":"커피 판매가격 지수가 안정 또는 하락했습니다. 일괄 가격 인상보다 메뉴 구성·추가 구매를 통해 객단가를 개선하는 방안을 검토하세요.";
  return value>0?"실질 민간소비가 전기보다 늘었습니다. 소비 회복이 매장 주문에도 나타나는지 확인하고 인기 품목부터 발주량을 조정하세요.":value<0?"실질 민간소비가 전기보다 줄었습니다. 향후 주문 감소 가능성에 대비해 신선 재료를 나눠 발주하고 재방문 고객을 관리하세요.":"실질 민간소비가 전기와 비슷합니다. 큰 폭의 매출 증가를 전제로 재고를 늘리기보다 실제 주문 추이를 기준으로 운영하세요.";
}
export default function ExternalFactorsPage() {
  const {storeId,setStoreId,stores,data,state,error,refresh}=useExternalFactorsController();
  const forecast=data?.forecast, weather=data?.weather, indicators=data?.economy?.indicators||[];
  const hours=weather?.todayForecasts||[];
  return <>
    <div className="panel-head"><div><p>EXTERNAL FACTORS</p><h1>외부요인 · 매출 전망</h1><p>오늘의 예상 매출과 앞으로의 소비 흐름을 확인하세요.</p></div><button type="button" className="outline-action" onClick={refresh} disabled={state==="loading"||state==="refreshing"}>자료 새로고침</button></div>
    <section className="panel external-factor-toolbar"><label htmlFor="forecast-store">분석 매장</label><select id="forecast-store" value={storeId} onChange={e=>setStoreId(e.target.value)}><option value="all">전체 매장</option>{stores.map(s=><option key={s.id} value={s.id}>{s.name}</option>)}</select>{data?.generatedAt&&<small>조회 {new Date(data.generatedAt).toLocaleString("ko-KR")}</small>}</section>
    {state==="loading"&&<section className="panel" role="status">기상청 예보와 최신 경제지표를 불러오고 있습니다.</section>}
    {error&&<section className="panel" role="alert"><p className="external-factor-unavailable">{error}</p></section>}
    {data&&<>
      <section className="panel external-sales-context"><div className="panel-head"><div><h2>오늘 마감 예상 매출</h2><p>{forecast?.date||data.todaySales?.date} · 영업 종료 23:00 기준</p></div><span className="support-ai-badge">조건부 예상</span></div>
        {forecast?.ok?<><div className="external-sales-values"><div><small>현재까지 매출</small><strong>{amount(forecast.actual)}</strong></div><div><small>{forecast.weatherApplied?"날씨 가정 반영 예상":"주문 흐름 기준 예상"}</small><strong>{amount(forecast.estimate)}</strong></div><div><small>주문 흐름 기준 예상</small><strong>{amount(forecast.baseline)}</strong></div></div><div className="external-impact-reading"><strong>예상 범위 {amount(forecast.low)} ~ {amount(forecast.high)}</strong><p>{forecast.weatherBasis}</p><small>{forecast.sampleRule} {forecast.sampleCount}일 · {forecast.throughTime}까지 주문 반영</small></div><details className="external-factor-notice"><summary>계산 기준 보기</summary><p>{forecast.method}</p><p>비교 날짜: {(forecast.sampleDates||[]).join(", ")}</p></details></>:<p className="external-factor-unavailable">{forecast?.message||"예상 매출 자료가 없습니다."}</p>}
      </section>
      <section className="panel external-sales-context"><div className="panel-head"><div><h2>오늘 단기예보</h2><p>서울 대표 격자 · 기상청 예보</p></div></div>
        {!weather?.ok?<p className="external-factor-unavailable">{weather?.message||"단기예보 조회에 실패했습니다."}</p>:hours.length?<><div className="forecast-hour-grid">{hours.map(h=><article key={h.date+h.time}><small>{h.time.slice(0,2)}:{h.time.slice(2)}</small><strong>{h.temperatureC}°C</strong><span>{h.sky} · 강수 {h.rainProbability}%</span></article>)}</div><p className="external-factor-notice">최근 발표에 포함된 오늘 시간대 예보입니다. 관측 실황이나 하루 전체 평균을 의미하지 않습니다.</p></>:<p className="external-factor-unavailable">최근 발표에 오늘 시간대 예보가 없습니다. 주문 흐름 기준 예상만 표시합니다.</p>}
      </section>
      <section className="panel external-operating-panel"><div className="panel-head"><div><h2>앞으로의 매출 분석</h2><p>CCSI · 커피(외식) 물가 · 실질 민간소비 전기비</p></div></div><div className="economic-outlook-grid">{indicators.map(item=><article className="external-economy-comparison" key={item.statCode+item.category}><h3>{item.name}</h3><small>{item.period||"기준시점 확인 불가"}</small><h2>{valueText(item.currentValue)} <small>{item.unit||"지수"}</small></h2><p>{item.change==null?"직전 비교값 없음":"직전 자료 대비 "+(item.change>0?"+":"")+valueText(item.change)+(item.unit==="%"?"%p":"p")}</p><p>{outlook(item)}</p>{item.previousValue!=null&&<small>{item.previousPeriodLabel} {valueText(item.previousValue)} → {item.period} {valueText(item.currentValue)}</small>}</article>)}</div>{!indicators.length&&<p className="external-factor-unavailable">{data.economy?.message||"경제지표를 조회하지 못했습니다."}</p>}<p className="external-factor-notice">월간·분기 전국 지표를 이용한 방향성 분석입니다. 이 세 지표만으로 개별 매장의 미래 매출액이나 증가율을 확정할 수 없습니다.</p></section>
    </>}
  </>;
}
