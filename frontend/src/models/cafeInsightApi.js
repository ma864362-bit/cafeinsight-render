export const API_BASE = (import.meta.env.VITE_API_BASE_URL || (import.meta.env.PROD ? "" : "http://localhost:8080")).replace(/\/$/, "");

/** Model: HTTP API access lives here so pages do not own server configuration. */
export function apiRequest(path, options) {
  const url = /^https?:\/\//i.test(path) ? path : `${API_BASE}${path}`;
  return fetch(url, { ...options, credentials: "include" });
}

export const cafeInsightApi = {
  login: (email, password) => apiRequest("/api/auth/login", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email, password }) }),
  currentAccount: () => apiRequest("/api/auth/me", { cache: "no-store" }),
  logout: () => apiRequest("/api/auth/logout", { method: "POST" }),
  getMessageStores: () => apiRequest("/api/messages", { cache: "no-store" }),
  getStaffOverview: (days) => apiRequest(`/api/staff/overview?days=${encodeURIComponent(days)}`, { cache: "no-store" }),
  getConversation: (storeId) => apiRequest(`/api/messages/${encodeURIComponent(storeId)}`, { cache: "no-store" }),
  sendMessage: (storeId, body) => apiRequest("/api/messages", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ storeId, body }) }),
  alignDemoDate: () => apiRequest("/api/orders/demo-date", { method: "POST" }),
  getSales: (from, to) => apiRequest(`/api/sales?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`, { cache: "no-store" }),
  getExternalFactors: (storeId = "all", refresh = false) => apiRequest(`/api/analyses/external-factors?storeId=${encodeURIComponent(storeId)}&refresh=${refresh}`, { cache: "no-store" }),
  getOrders: () => apiRequest("/api/orders", { cache: "no-store" }),
  getStores: () => apiRequest("/api/stores"),
  createStore: (payload) => apiRequest("/api/stores", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(payload) }),
  deleteStore: (id) => apiRequest(`/api/stores/${encodeURIComponent(id)}`, { method: "DELETE" }),
  analyzeSales: (payload) => apiRequest("/api/analyses/ai-sales", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(payload) }),
  getDailySalesAnalysis: (storeId) => apiRequest("/api/analyses/ai-sales/daily", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ storeId }) }),
  getDailySalesQuestions: (storeId) => apiRequest(`/api/analyses/ai-sales/daily/questions?storeId=${encodeURIComponent(storeId)}`, { cache: "no-store" }),
  askDailySalesQuestion: (storeId, question) => apiRequest("/api/analyses/ai-sales/daily/questions", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ storeId, question }) }),
  askGroq: (question) => apiRequest("/api/integrations/groq/ask", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ question }) }),
  getIntegrationStatus: () => apiRequest("/api/integrations/status", { cache: "no-store" }),
  testIntegration: (provider) => apiRequest(`/api/integrations/${provider}/test`, { method: "POST" }),
  getNotifications: () => apiRequest("/api/notifications", { cache: "no-store" }),
  markNotificationRead: (id) => apiRequest(`/api/notifications/${encodeURIComponent(id)}/read`, { method: "PATCH" }),
  markAllNotificationsRead: () => apiRequest("/api/notifications/read-all", { method: "POST" }),
};

export const STORE_API_URL = `${API_BASE}/api/stores`;
