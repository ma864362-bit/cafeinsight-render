import { useCallback, useEffect, useState } from "react";
import { cafeInsightApi } from "../models/cafeInsightApi";

/** Controller: loads the real external-factor API and coordinates page state. */
export function useExternalFactorsController() {
  const [storeId, setStoreId] = useState("all");
  const [stores, setStores] = useState([]);
  const [data, setData] = useState(null);
  const [state, setState] = useState("loading");
  const [error, setError] = useState("");
  const [refreshVersion, setRefreshVersion] = useState(0);

  useEffect(() => {
    let active = true;
    cafeInsightApi.getStores()
      .then(async response => {
        if (!response.ok) throw new Error("매장 목록을 가져오지 못했습니다.");
        return response.json();
      })
      .then(payload => { if (active) setStores(Array.isArray(payload) ? payload : []); })
      .catch(() => { if (active) setError("매장 목록을 불러오지 못했습니다."); });
    return () => { active = false; };
  }, []);

  const refresh = useCallback(() => setRefreshVersion(version => version + 1), []);

  useEffect(() => {
    let active = true;
    let pending = false;
    const load = async () => {
      if (pending) return;
      pending = true;
      if (active) { setState(current => current === "ready" ? "refreshing" : "loading"); setError(""); }
      try {
        const response = await cafeInsightApi.getExternalFactors(storeId, refreshVersion > 0);
        const payload = await response.json().catch(() => null);
        if (!response.ok) throw new Error(payload?.message || "외부요인 자료를 불러오지 못했습니다.");
        if (active) { setData(payload); setState("ready"); }
      } catch (cause) {
        if (active) { setError(cause.message || "외부요인 자료를 불러오지 못했습니다."); setState("error"); }
      } finally {
        pending = false;
      }
    };
    void load();
    const timer = window.setInterval(load, 15 * 60 * 1000);
    return () => { active = false; window.clearInterval(timer); };
  }, [storeId, refreshVersion]);

  return { storeId, setStoreId, stores, data, state, error, refresh };
}
