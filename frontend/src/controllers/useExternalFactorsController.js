import { useCallback, useEffect, useState } from "react";
import { cafeInsightApi } from "../models/cafeInsightApi";

/** Controller: loads the real external-factor API and coordinates page state. */
export function useExternalFactorsController() {
  const [data, setData] = useState(null);
  const [state, setState] = useState("loading");
  const [error, setError] = useState("");
  const [refreshVersion, setRefreshVersion] = useState(0);

  const refresh = useCallback(() => setRefreshVersion(version => version + 1), []);

  useEffect(() => {
    let active = true;
    let pending = false;
    let force = refreshVersion > 0;
    const load = async () => {
      if (pending) return;
      pending = true;
      if (active) { setState(current => current === "ready" ? "refreshing" : "loading"); setError(""); }
      try {
        const response = await cafeInsightApi.getExternalFactors("all", force);
        const payload = await response.json().catch(() => null);
        if (!response.ok) throw new Error(payload?.message || "외부요인 자료를 불러오지 못했습니다.");
        if (payload?.schemaVersion !== 2) throw new Error("서버가 이전 버전입니다. Eclipse에서 Spring Boot를 중지 후 다시 실행하세요. 배포 사이트는 새 백엔드를 함께 배포해야 합니다.");
        force = false;
        if (active) { setData(payload); setState("ready"); }
      } catch (cause) {
        if (active) { setError(cause.message || "외부요인 자료를 불러오지 못했습니다."); setState("error"); }
      } finally {
        pending = false;
      }
    };
    void load();
    const timer = window.setInterval(load, 30 * 1000);
    return () => { active = false; window.clearInterval(timer); };
  }, [refreshVersion]);

  return { data, state, error, refresh };
}
