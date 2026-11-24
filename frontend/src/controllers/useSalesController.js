import { useEffect, useState } from "react";
import { cafeInsightApi } from "../models/cafeInsightApi";

function seoulDateKey(date = new Date()) {
  const parts = Object.fromEntries(new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Seoul", year: "numeric", month: "2-digit", day: "2-digit",
  }).formatToParts(date).map(part => [part.type, part.value]));
  return `${parts.year}-${parts.month}-${parts.day}`;
}

export function salesDateRange(period, today = new Date()) {
  const to = seoulDateKey(today);
  const start = new Date(`${to}T00:00:00Z`);
  if (period === "한 달") start.setUTCDate(start.getUTCDate() - 29);
  else if (period === "7일") start.setUTCDate(start.getUTCDate() - 6);
  return { from: start.toISOString().slice(0, 10), to };
}

let demoDateRequest = null;
export function ensureDemoVisitDate() {
  const day = seoulDateKey();
  if (demoDateRequest?.day === day) return demoDateRequest.promise;
  const promise = cafeInsightApi.alignDemoDate()
    .then(response => {
      if (!response.ok) throw new Error("시연 매출 날짜를 맞추지 못했습니다.");
      return response.json();
    })
    .catch(error => {
      if (demoDateRequest?.promise === promise) demoDateRequest = null;
      throw error;
    });
  demoDateRequest = { day, promise };
  return promise;
}

/** Controller: owns the date selection, loading state, and 30-second refresh. */
export function useSalesController(period) {
  const [data, setData] = useState(null);
  const [failedRange, setFailedRange] = useState("");
  const { from, to } = salesDateRange(period);
  const rangeKey = `${from}:${to}`;

  useEffect(() => {
    let active = true;
    let pending = false;
    const load = () => {
      if (pending) return;
      pending = true;
      ensureDemoVisitDate()
        .then(() => cafeInsightApi.getSales(from, to))
        .then(response => { if (!response.ok) throw new Error("매출 요청 실패"); return response.json(); })
        .then(payload => { if (active) { setData(payload); setFailedRange(""); } })
        .catch(() => { if (active) setFailedRange(rangeKey); })
        .finally(() => { pending = false; });
    };
    load();
    const timer = window.setInterval(load, 30000);
    return () => { active = false; window.clearInterval(timer); };
  }, [from, to, rangeKey]);

  const dataMatchesRange = data?.from === from && data?.to === to;
  const state = dataMatchesRange ? "ready" : failedRange === rangeKey ? "error" : "loading";
  return { data, state };
}
