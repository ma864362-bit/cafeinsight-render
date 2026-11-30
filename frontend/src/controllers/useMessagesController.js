import { useEffect, useState } from "react";
import { cafeInsightApi } from "../models/cafeInsightApi";

async function readResponse(response) {
  if (!response.ok) throw new Error(response.status === 401 ? "로그인이 만료되었습니다. 다시 로그인하세요." : "메시지를 불러오지 못했습니다.");
  return response.json();
}

/** Loads only the stores and conversations allowed by the signed-in account. */
export function useMessagesController(account, onRead) {
  const [stores, setStores] = useState([]);
  const [selectedId, setSelectedId] = useState(account.role === "STAFF" ? String(account.storeId) : "");
  const [messages, setMessages] = useState([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    async function loadStores() {
      try {
        const result = await readResponse(await cafeInsightApi.getMessageStores());
        if (!active) return;
        setStores(result.stores || []);
        setSelectedId(current => current || String(result.stores?.[0]?.id || ""));
        setError("");
      } catch (cause) { if (active) setError(cause.message); }
    }
    void loadStores();
    const timer = window.setInterval(loadStores, 10000);
    return () => { active = false; window.clearInterval(timer); };
  }, [account.email]);

  useEffect(() => {
    if (!selectedId) return undefined;
    let active = true;
    async function loadConversation() {
      if (document.hidden) return;
      try {
        const result = await readResponse(await cafeInsightApi.getConversation(selectedId));
        if (active) {
          setMessages(result.messages || []);
          setStores(current => current.map(store => String(store.id) === selectedId ? { ...store, unreadCount: 0 } : store));
          onRead?.();
          setError("");
        }
      } catch (cause) { if (active) setError(cause.message); }
    }
    setMessages([]);
    void loadConversation();
    const timer = window.setInterval(loadConversation, 10000);
    document.addEventListener("visibilitychange", loadConversation);
    return () => { active = false; window.clearInterval(timer); document.removeEventListener("visibilitychange", loadConversation); };
  }, [selectedId, account.email, onRead]);

  async function send(body) {
    if (!selectedId || busy) return false;
    setBusy(true);
    setError("");
    try {
      const result = await readResponse(await cafeInsightApi.sendMessage(Number(selectedId), body));
      setMessages(result.messages || []);
      const updated = await readResponse(await cafeInsightApi.getMessageStores());
      setStores(updated.stores || []);
      onRead?.();
      return true;
    } catch (cause) {
      setError(cause.message === "메시지를 불러오지 못했습니다." ? "메시지를 보내지 못했습니다." : cause.message);
      return false;
    } finally { setBusy(false); }
  }

  return { stores, selectedId, setSelectedId, messages, error, busy, send };
}
