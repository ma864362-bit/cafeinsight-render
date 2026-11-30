import { useEffect, useState } from "react";
import { cafeInsightApi } from "../models/cafeInsightApi";

const periodDays = { "하루": 1, "7일": 7, "한 달": 30 };

/** Refreshes the signed-in employee's own store data every 30 seconds. */
export function useStaffOverviewController(period) {
  const [data, setData] = useState(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(true);
  const days = periodDays[period] || 7;

  useEffect(() => {
    let active = true;
    let pending = false;
    setLoading(true);
    setData(null);
    setError("");
    async function load() {
      if (pending || document.hidden) return;
      pending = true;
      try {
        const response = await cafeInsightApi.getStaffOverview(days);
        if (!response.ok) throw new Error(response.status === 401 ? "로그인이 만료되었습니다. 다시 로그인하세요." : "매장 정보를 불러오지 못했습니다.");
        const result = await response.json();
        if (active) { setData(result); setError(""); }
      } catch (cause) { if (active) setError(cause.message); }
      finally { pending = false; if (active) setLoading(false); }
    }
    void load();
    const timer = window.setInterval(load, 30000);
    const onReturn = () => { if (!document.hidden) void load(); };
    document.addEventListener("visibilitychange", onReturn);
    window.addEventListener("focus", onReturn);
    return () => {
      active = false;
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", onReturn);
      window.removeEventListener("focus", onReturn);
    };
  }, [days]);

  return { data, loading, error };
}
