package kr.cafeinsight.api.analysis;

import java.time.*;
import java.util.*;
import kr.cafeinsight.api.sales.SalesService;
import org.springframework.stereotype.Service;

/** Model: order-history projection; weather coefficients are explicit scenario assumptions. */
@Service
public class SalesForecastService {
    private final SalesService sales;
    public SalesForecastService(SalesService sales) { this.sales = sales; }
    public Map<String,Object> forecast(String storeId, Map<String,Object> weather) {
        try {
            LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
            LocalTime now = LocalTime.now(ZoneId.of("Asia/Seoul")).withNano(0);
            var full = sales.findOrderTotalsByDate(today.minusDays(28), today.minusDays(1), LocalTime.of(23,59,59), storeId);
            var partial = sales.findOrderTotalsByDate(today.minusDays(28), today.minusDays(1), now, storeId);
            var current = sales.findOrderTotalsByDate(today, today, now, storeId);
            double actual = current.isEmpty() ? 0 : number(current.get(0).get("sales"));
            boolean aggregated = full.size() < 3;
            double elapsedShare = 0;
            if (aggregated) {
                var history = select(sales.findSummary(today.minusDays(28), today.minusDays(1)),storeId);
                full = maps(history.get("daily")).stream().filter(r -> number(r.get("orderCount")) > 0).toList();
                double total=0, before=0;
                for (var hour:maps(history.get("hourly"))) {
                    var match=java.util.regex.Pattern.compile("(\\d+)~(\\d+)").matcher(String.valueOf(hour.get("timeSlot")));
                    if(!match.find()) continue;
                    double start=Math.max(7,Double.parseDouble(match.group(1))), end=Math.min(23,Double.parseDouble(match.group(2)));
                    if(end<=start) continue;
                    double value=number(hour.get("sales")); total+=value;
                    before+=value*Math.max(0,Math.min(1,(now.toSecondOfDay()/3600.0-start)/(end-start)));
                }
                elapsedShare=total>0?before/total:Math.max(0,Math.min(1,(now.toSecondOfDay()/3600.0-7)/16));
                if(current.isEmpty()) actual=number(select(sales.findSummary(today,today),storeId).get("totalSales"));
            }
            var sample = full.stream().filter(r -> LocalDate.parse(r.get("date").toString()).getDayOfWeek() == today.getDayOfWeek()).toList();
            String rule = "최근 28일 같은 요일";
            if (sample.size() < 3) {
                sample = full.stream().filter(r -> (LocalDate.parse(r.get("date").toString()).getDayOfWeek().getValue() >= 6) == (today.getDayOfWeek().getValue() >= 6)).toList();
                rule = "최근 28일 평일·주말 구분";
            }
            if (sample.size() < 3) return Map.of("ok",false,"message","예상 매출을 계산할 비교 날짜가 3일 이상 필요합니다.","sampleCount",sample.size());
            Set<String> dates = new HashSet<>(); sample.forEach(r -> dates.add(r.get("date").toString()));
            double daily = sample.stream().mapToDouble(r -> number(r.get("sales"))).average().orElse(0);
            double elapsed = partial.stream().filter(r -> dates.contains(r.get("date").toString())).mapToDouble(r -> number(r.get("sales"))).sum()/sample.size();
            if (aggregated) elapsed=daily*elapsedShare;
            double pace = elapsed > 0 && !now.isBefore(LocalTime.of(9,0)) ? Math.max(0.5,Math.min(1.5,actual/elapsed)) : 1;
            double remaining = Math.max(0,daily-elapsed)*pace;
            if (!now.isBefore(LocalTime.of(23,0))) remaining=0;
            List<Map<String,Object>> future = new ArrayList<>();
            Object raw = weather.get("todayForecasts");
            if (raw instanceof List<?> list) for(Object row:list) if(row instanceof Map<?,?> map) {
                String time = String.valueOf(map.get("time"));
                if (time.matches("\\d{4}") && Integer.parseInt(time) >= now.getHour()*100+now.getMinute() && Integer.parseInt(time)<2300) {
                    Map<String,Object> point=new HashMap<>(); map.forEach((k,v)->point.put(k.toString(),v)); future.add(point);
                }
            }
            boolean weatherAvailable=Boolean.TRUE.equals(weather.get("ok"))&&!future.isEmpty();
            double factor=1;
            String basis="오늘 남은 영업시간 예보가 없어 매출 기록 기준으로만 추정했습니다.";
            String weatherReason="남은 영업시간의 날씨 예보가 없습니다.";
            if(weatherAvailable) {
                double rain=future.stream().mapToDouble(r->number(r.get("rainProbability"))).max().orElse(0);
                var temps=future.stream().filter(r->r.get("temperatureC")!=null&&!r.get("temperatureC").toString().isBlank()).toList();
                double temp=temps.stream().mapToDouble(r->number(r.get("temperatureC"))).average().orElse(15);
                boolean wet=future.stream().anyMatch(r->{ Object type=r.get("precipitationType"); return type!=null&&!type.toString().isBlank()&&!"없음".equals(type); });
                List<String> weatherSignals=new ArrayList<>();
                if(rain>=60||wet) { factor-=0.10; weatherSignals.add("비 예보"); }
                if(temp<=5) { factor-=0.05; weatherSignals.add("추운 기온"); }
                else if(temp>=32) { factor-=0.05; weatherSignals.add("무더운 기온"); }
                weatherReason=weatherSignals.isEmpty()?"비나 심한 추위·더위 예보가 없습니다.":"남은 시간에 "+String.join("과 ",weatherSignals)+"가 있습니다.";
                basis=String.format(Locale.KOREA,"남은 시간 강수확률 최고 %.0f%%, 예보기온 평균 %.1f°C. 강수 -10%%·추위/폭염 -5%%는 검증되지 않은 운영 가정이며 남은 매출에만 적용합니다.",rain,temp);
            }
            double baseline=actual+remaining, estimate=actual+remaining*factor;
            var result=new LinkedHashMap<String,Object>();
            result.put("ok",true); result.put("date",today.toString()); result.put("throughTime",now.toString());
            result.put("actual",Math.round(actual)); result.put("baseline",Math.round(baseline)); result.put("estimate",Math.round(estimate));
            result.put("low",Math.round(actual+remaining*factor*0.8)); result.put("high",Math.round(actual+remaining*factor*1.2));
            result.put("weatherApplied",weatherAvailable); result.put("weatherAdjustmentPercent",Math.round((factor-1)*100));
            result.put("weatherReason",weatherReason);
            result.put("usualDaily",Math.round(daily));
            result.put("differencePercent",daily>0?Math.round((estimate/daily-1)*100):0);
            result.put("direction",estimate>=daily?"HIGHER":"LOWER");
            result.put("directionCertain",estimate>=daily?Math.round(actual+remaining*factor*0.8)>daily:Math.round(actual+remaining*factor*1.2)<daily);
            result.put("sampleCount",sample.size()); result.put("sampleDates",dates.stream().sorted().toList()); result.put("sampleRule",rule);
            result.put("method",(aggregated?"과거 주문 상세가 없어 일별 매출과 시간대별 합계를 사용합니다. 시간대 안에서는 매출이 균등하게 발생한다고 가정합니다. ":"")+"과거 같은 시각 이후 매출 평균 × 오늘 주문 속도(0.5~1.5배) + 오늘 누계. 범위는 남은 매출 ±20% 민감도이며 통계적 신뢰구간이 아닙니다.");
            result.put("weatherBasis",basis); return result;
        } catch(RuntimeException e) { return Map.of("ok",false,"message","매출 기록 조회에 실패했습니다. 주문 DB 연결을 확인하세요."); }
    }
    private static double number(Object v) { try {return Double.parseDouble(String.valueOf(v));}catch(RuntimeException e){return 0;} }
    @SuppressWarnings("unchecked") private static List<Map<String,Object>> maps(Object v) {return v instanceof List<?>?(List<Map<String,Object>>)v:List.of();}
    private static Map<String,Object> select(Map<String,Object> summary,String storeId) {
        if(storeId==null||storeId.isBlank()||"all".equals(storeId))return summary;
        return maps(summary.get("stores")).stream().filter(s->storeId.equals(String.valueOf(s.get("id")))).findFirst().orElse(Map.of());
    }
}
