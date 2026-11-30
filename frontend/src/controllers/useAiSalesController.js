import { useEffect, useRef, useState } from "react";
import { cafeInsightApi } from "../models/cafeInsightApi";
import { useSalesController } from "./useSalesController";

async function requestAiAnalysis(storeId, question) {
  const response = await cafeInsightApi.analyzeSales({ storeId, days: 1, question });
  const result = await response.json().catch(() => null);
  if (!response.ok || !result?.ok) throw new Error(result?.message || "AI 분석을 받지 못했습니다.");
  return result;
}

async function requestDailyAnalysis(storeId) {
  const response = await cafeInsightApi.getDailySalesAnalysis(storeId);
  const result = await response.json().catch(() => null);
  if (!response.ok || !result?.ok) throw new Error(result?.message || "오늘의 AI 분석을 받지 못했습니다.");
  return result;
}

/** Controller: keeps the automatic daily summary separate from follow-up replies. */
export function useAiSalesController() {
  const { data, state } = useSalesController("하루");
  const [storeId, setStoreId] = useState("all");
  const [question, setQuestion] = useState("");
  const [analysis, setAnalysis] = useState(null);
  const [followUpAnswers, setFollowUpAnswers] = useState([]);
  const [followUpError, setFollowUpError] = useState("");
  const [followUpBusy, setFollowUpBusy] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const selectionRef = useRef(storeId);
  const autoAnalysisKeyRef = useRef("");

  const stores = data?.stores ?? [];
  const selected = stores.find(store => String(store.id) === storeId);
  const orderCount = Number(storeId === "all" ? data?.orderCount : selected?.orderCount) || 0;
  const hasOrders = orderCount > 0;

  function selectStore(nextStoreId) {
    selectionRef.current = nextStoreId;
    setStoreId(nextStoreId);
  }

  useEffect(() => {
    setAnalysis(null);
    setFollowUpAnswers([]);
    setFollowUpError("");
    setError("");
    setBusy(false);
    setFollowUpBusy(false);
  }, [storeId]);

  async function askFollowUp(event) {
    event.preventDefault();
    const askedQuestion = question.trim();
    if (!askedQuestion || busy || followUpBusy || state !== "ready" || orderCount === 0) return;
    const requestedSelection = storeId;
    setFollowUpBusy(true);
    setFollowUpError("");
    try {
      const result = await requestAiAnalysis(requestedSelection, askedQuestion);
      if (selectionRef.current === requestedSelection) {
        setFollowUpAnswers(items => [{
          question: askedQuestion,
          answer: result.answer,
          model: result.model,
          time: new Date().toLocaleString("ko-KR"),
        }, ...items]);
        setQuestion("");
      }
    } catch (cause) {
      if (selectionRef.current === requestedSelection) setFollowUpError(cause.message || "AI 분석 서버에 연결하지 못했습니다.");
    } finally {
      if (selectionRef.current === requestedSelection) setFollowUpBusy(false);
    }
  }

  useEffect(() => {
    if (state !== "ready" || !hasOrders) return undefined;
    const requestedSelection = storeId;
    const key = `${data?.to || "today"}:${requestedSelection}`;
    if (autoAnalysisKeyRef.current === key) return undefined;
    autoAnalysisKeyRef.current = key;
    setBusy(true);
    setAnalysis(null);
    setError("");
    requestDailyAnalysis(requestedSelection)
      .then(result => {
        if (autoAnalysisKeyRef.current === key && selectionRef.current === requestedSelection) {
          setAnalysis({ answer: result.answer, model: result.model,
            time: new Date(result.analyzedAt).toLocaleString("ko-KR") });
        }
      })
      .catch(cause => {
        if (autoAnalysisKeyRef.current === key && selectionRef.current === requestedSelection) setError(cause.message || "AI 분석 서버에 연결하지 못했습니다.");
      })
      .finally(() => {
        if (autoAnalysisKeyRef.current === key && selectionRef.current === requestedSelection) setBusy(false);
      });
    return undefined;
  }, [state, storeId, data?.to, hasOrders]);

  return {
    data, state, storeId, selectStore, question, setQuestion, analysis,
    followUpAnswers, followUpError, followUpBusy, error, busy,
    stores, selected, orderCount, askFollowUp,
  };
}
