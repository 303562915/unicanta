(() => {
  "use strict";

  const byId = (id) => document.getElementById(id);
  const ui = {
    access: byId("access-state"), accessTitle: byId("access-title"), accessMessage: byId("access-message"),
    workspace: byId("workspace"), pendingCount: byId("pending-count"), notice: byId("notice"),
    searchForm: byId("search-form"), search: byId("search"), searchButton: byId("search-button"),
    refresh: byId("refresh"), list: byId("applications"), listState: byId("list-state"),
    pagination: byId("pagination"), previous: byId("previous"), next: byId("next"), pageLabel: byId("page-label"),
    detailPanel: byId("detail-panel"), detailState: byId("detail-state"), detailContent: byId("detail-content"),
    closeDetail: byId("close-detail"), applicantName: byId("applicant-name"), applicantMeta: byId("applicant-meta"),
    applicationId: byId("application-id"), appCount: byId("app-count"), appFilter: byId("app-filter"),
    appFilterState: byId("app-filter-state"), apps: byId("apps"), approve: byId("approve"), reject: byId("reject"),
    dialog: byId("confirmation"), confirmationTitle: byId("confirmation-title"),
    confirmationMessage: byId("confirmation-message"), confirmationError: byId("confirmation-error"),
    cancel: byId("cancel-review"), confirm: byId("confirm-review"),
  };
  const endpoints = Object.freeze({
    list: "/api/v1/research-review/list",
    detail: "/api/v1/research-review/detail",
    review: "/api/v1/research-review/review",
  });
  const state = {
    key: "", epoch: 0, listRequest: 0, detailRequest: 0, limit: 20, offset: 0, query: "",
    total: 0, hasMore: false, listLoading: false, selected: null, apps: [], detailReady: false,
    reviewing: false, decision: null,
  };
  const requests = new Set();
  const dateFormat = new Intl.DateTimeFormat("zh-CN", { dateStyle: "medium", timeStyle: "short" });

  class ApiError extends Error {
    constructor(message, status = 0, code = "") {
      super(message);
      this.status = status;
      this.code = code;
    }
  }

  function errorMessage(status, code) {
    if (status === 401 || code === "unauthorized") return "专用审核链接已失效或不完整，请使用最新的完整链接。";
    if (code === "forbidden_origin") return "请直接在浏览器中打开专用审核链接。";
    if (status === 429) return "操作过于频繁，请稍等片刻后重试。";
    if (code === "review_not_configured") return "审核服务暂时未就绪，请稍后刷新。";
    if (status === 409) return "这份申请已被处理或已更新，列表已刷新。";
    return "暂时无法完成操作，请稍后重试。";
  }

  async function api(action, payload) {
    const controller = new AbortController();
    const accessKey = state.key;
    requests.add(controller);
    const timeout = setTimeout(() => controller.abort(), 20000);
    try {
      const response = await fetch(endpoints[action], {
        method: "POST", credentials: "omit", cache: "no-store", mode: "same-origin", redirect: "error",
        referrerPolicy: "no-referrer", signal: controller.signal,
        headers: { "Content-Type": "application/json", "X-Research-Review-Key": accessKey },
        body: JSON.stringify(payload),
      });
      let result;
      try {
        result = await response.json();
      } catch {
        throw new ApiError("服务返回异常，请稍后重试。", response.status);
      }
      if (!response.ok) throw new ApiError(errorMessage(response.status, result?.error), response.status, result?.error);
      return result;
    } catch (error) {
      if (error instanceof ApiError) throw error;
      const message = action === "review"
        ? "暂未确认审核结果，请刷新列表确认后再操作。"
        : error.name === "AbortError" ? "请求超时，请重试。" : "网络连接失败，请检查网络后重试。";
      throw new ApiError(message);
    } finally {
      clearTimeout(timeout);
      requests.delete(controller);
    }
  }

  function showNotice(message, isError = false) {
    ui.notice.textContent = message;
    ui.notice.classList.toggle("is-error", isError);
    ui.notice.hidden = !message;
  }

  function setControls() {
    const blocked = state.listLoading || state.reviewing;
    for (const element of [ui.search, ui.searchButton, ui.refresh]) element.disabled = blocked;
    ui.previous.disabled = blocked || state.offset === 0;
    ui.next.disabled = blocked || !state.hasMore;
    for (const button of ui.list.querySelectorAll("button")) button.disabled = blocked;
    ui.closeDetail.disabled = state.reviewing;
    ui.appFilter.disabled = state.reviewing;
    ui.approve.disabled = state.reviewing || !state.detailReady;
    ui.reject.disabled = state.reviewing || !state.detailReady;
    ui.cancel.disabled = state.reviewing;
    ui.confirm.disabled = state.reviewing;
  }

  function clearDetail(message = "选择一份申请，查看应用清单后进行审核。") {
    state.detailRequest += 1;
    state.selected = null;
    state.apps = [];
    state.detailReady = false;
    ui.apps.replaceChildren();
    ui.appFilter.value = "";
    ui.appFilterState.textContent = "";
    ui.appFilterState.hidden = true;
    ui.appCount.textContent = "";
    ui.applicantName.textContent = "";
    ui.applicantMeta.textContent = "";
    ui.applicationId.textContent = "";
    ui.detailContent.hidden = true;
    ui.detailState.textContent = message;
    ui.detailState.hidden = false;
    ui.closeDetail.hidden = true;
    ui.detailPanel.setAttribute("aria-busy", "false");
    for (const card of ui.list.children) card.classList.remove("is-selected");
    setControls();
  }

  function closeDialog() {
    if (ui.dialog.open) ui.dialog.close();
    state.decision = null;
  }

  function showAccessState(title, message) {
    clearDetail();
    closeDialog();
    ui.list.replaceChildren();
    ui.workspace.hidden = true;
    ui.pendingCount.hidden = true;
    ui.accessTitle.textContent = title;
    ui.accessMessage.textContent = message;
    ui.access.hidden = false;
  }

  function handleAccessError(error) {
    if (error.status !== 401 && error.code !== "forbidden_origin") return false;
    state.listRequest += 1;
    showAccessState("请使用专用审核链接", error.message);
    return true;
  }

  function applicantName(item) {
    return typeof item.display_name === "string" && item.display_name.trim()
      ? item.display_name.trim() : "用户 #" + String(item.owner);
  }

  function createdAt(value) {
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? "时间待补充" : dateFormat.format(date);
  }

  function renderApplications(items) {
    const fragment = document.createDocumentFragment();
    for (const item of items) {
      const card = document.createElement("li");
      card.className = "application-card";
      const name = document.createElement("h3");
      name.textContent = applicantName(item);
      const meta = document.createElement("p");
      meta.textContent = "用户 #" + String(item.owner) + " · " + createdAt(item.created_at);
      const button = document.createElement("button");
      button.type = "button";
      button.className = "text-button";
      button.textContent = "查看申请 →";
      button.setAttribute("aria-label", "查看" + applicantName(item) + "的申请");
      button.addEventListener("click", () => openDetail(item, card));
      card.append(name, meta, button);
      fragment.append(card);
    }
    ui.list.replaceChildren(fragment);
  }

  async function loadList(offset = state.offset) {
    if (!state.key || state.reviewing) return;
    const request = ++state.listRequest;
    const epoch = state.epoch;
    clearDetail();
    state.listLoading = true;
    state.offset = offset;
    ui.list.replaceChildren();
    ui.pagination.hidden = true;
    ui.listState.textContent = "正在加载申请…";
    ui.listState.hidden = false;
    ui.list.setAttribute("aria-busy", "true");
    setControls();
    try {
      const result = await api("list", { q: state.query, limit: state.limit, offset });
      if (request !== state.listRequest || epoch !== state.epoch) return;
      if (!Array.isArray(result.items) || !Number.isFinite(Number(result.total))) throw new ApiError("申请列表返回异常，请稍后重试。");
      state.total = Math.max(0, Number(result.total));
      state.hasMore = result.has_more === true;
      if (result.items.length === 0 && offset > 0) {
        const lastOffset = state.total > 0 ? Math.floor((state.total - 1) / state.limit) * state.limit : 0;
        if (lastOffset < offset) {
          await loadList(lastOffset);
          return;
        }
      }
      renderApplications(result.items);
      ui.pendingCount.textContent = (state.query ? "搜索结果 " : "待审核 ") + String(state.total);
      ui.pendingCount.hidden = false;
      ui.listState.textContent = state.query ? "没有找到符合条件的待审核申请。" : "目前没有待审核申请。";
      ui.listState.hidden = result.items.length > 0;
      ui.pageLabel.textContent = String(offset + 1) + "–" + String(offset + result.items.length) + " / " + String(state.total);
      ui.pagination.hidden = result.items.length === 0;
    } catch (error) {
      if (request !== state.listRequest || epoch !== state.epoch) return;
      if (handleAccessError(error)) return;
      ui.listState.textContent = error.message + " 点击“刷新”重新加载。";
      ui.listState.hidden = false;
      ui.pendingCount.hidden = true;
    } finally {
      if (request === state.listRequest && epoch === state.epoch) {
        state.listLoading = false;
        ui.list.setAttribute("aria-busy", "false");
        setControls();
      }
    }
  }

  function renderApps() {
    const query = ui.appFilter.value.trim().toLocaleLowerCase();
    const filtered = query ? state.apps.filter((app) => (app.name + " " + app.packageName).toLocaleLowerCase().includes(query)) : state.apps;
    const fragment = document.createDocumentFragment();
    for (const app of filtered) {
      const item = document.createElement("li");
      const name = document.createElement("span");
      name.className = "app-name";
      name.textContent = app.name || "未命名应用";
      const packageName = document.createElement("span");
      packageName.className = "app-package";
      packageName.textContent = app.packageName;
      item.append(name, packageName);
      fragment.append(item);
    }
    ui.apps.replaceChildren(fragment);
    ui.appFilterState.textContent = filtered.length === 0 ? "没有符合条件的应用。" : "找到 " + String(filtered.length) + " 个应用";
    ui.appFilterState.hidden = !query && state.apps.length > 0;
  }

  async function openDetail(item, card) {
    if (state.reviewing || state.listLoading) return;
    clearDetail("正在加载应用清单…");
    const request = state.detailRequest;
    const epoch = state.epoch;
    state.selected = item;
    card.classList.add("is-selected");
    ui.closeDetail.hidden = false;
    ui.detailPanel.setAttribute("aria-busy", "true");
    if (window.matchMedia("(max-width: 760px)").matches) ui.detailPanel.scrollIntoView({ block: "start" });
    try {
      const result = await api("detail", { id: item.id });
      if (request !== state.detailRequest || epoch !== state.epoch) return;
      if (result.id !== item.id || !Array.isArray(result.apps) || !result.apps.every((app) => typeof app?.name === "string" && typeof app.packageName === "string")) {
        throw new ApiError("应用清单返回异常，请稍后重试。");
      }
      state.apps = result.apps;
      state.detailReady = true;
      ui.applicantName.textContent = applicantName(item);
      ui.applicantMeta.textContent = "用户 #" + String(item.owner) + " · " + createdAt(item.created_at);
      ui.applicationId.textContent = "申请编号：" + item.id;
      ui.appCount.textContent = "（" + String(state.apps.length) + " 个）";
      renderApps();
      ui.detailState.hidden = true;
      ui.detailContent.hidden = false;
    } catch (error) {
      if (request !== state.detailRequest || epoch !== state.epoch) return;
      if (handleAccessError(error)) return;
      if (error.status === 409) {
        showNotice(error.message, true);
        await loadList();
        return;
      }
      clearDetail(error.message + " 请重新选择申请重试。");
    } finally {
      if (request === state.detailRequest && epoch === state.epoch) {
        ui.detailPanel.setAttribute("aria-busy", "false");
        setControls();
      }
    }
  }

  function askReview(action) {
    if (!state.detailReady || !state.selected || state.reviewing) return;
    state.decision = { id: state.selected.id, action, epoch: state.epoch };
    const approve = action === "approve";
    ui.confirmationTitle.textContent = approve ? "通过这份申请？" : "驳回这份申请？";
    ui.confirmationMessage.textContent = approve
      ? "通过后，该用户可使用科研助手；本次上传的应用清单会被清除。"
      : "驳回后，该用户可重新申请；本次上传的应用清单会被清除。";
    ui.confirm.textContent = approve ? "确认通过" : "确认驳回";
    ui.confirmationError.textContent = "";
    ui.confirmationError.hidden = true;
    ui.dialog.showModal();
  }

  async function confirmReview() {
    const decision = state.decision;
    if (!decision || state.reviewing || decision.epoch !== state.epoch) return;
    state.reviewing = true;
    ui.confirm.textContent = "正在处理…";
    setControls();
    try {
      const result = await api("review", { id: decision.id, action: decision.action });
      if (decision.epoch !== state.epoch) return;
      const expectedStatus = decision.action === "approve" ? "approved" : "rejected";
      if (result.ok !== true || result.id !== decision.id || result.status !== expectedStatus) throw new ApiError("暂未确认审核结果，请刷新列表确认后再操作。");
      closeDialog();
      clearDetail();
      showNotice(decision.action === "approve" ? "申请已通过，应用清单已清除。" : "申请已驳回，应用清单已清除。");
      state.reviewing = false;
      await loadList();
    } catch (error) {
      if (decision.epoch !== state.epoch) return;
      if (handleAccessError(error)) return;
      if (error.status === 409 || error.status === 0) {
        closeDialog();
        clearDetail();
        showNotice(error.message, true);
        state.reviewing = false;
        await loadList();
        return;
      }
      ui.confirmationError.textContent = error.message;
      ui.confirmationError.hidden = false;
      ui.confirm.textContent = decision.action === "approve" ? "确认通过" : "确认驳回";
    } finally {
      if (decision.epoch === state.epoch) {
        state.reviewing = false;
        setControls();
      }
    }
  }

  function startFromLink() {
    state.epoch += 1;
    for (const controller of requests) controller.abort();
    state.listRequest += 1;
    state.listLoading = false;
    state.reviewing = false;
    state.query = "";
    state.offset = 0;
    state.key = "";
    ui.search.value = "";
    showNotice("");
    closeDialog();
    clearDetail();
    const params = new URLSearchParams(window.location.hash.slice(1));
    const key = params.get("key");
    if (params.getAll("key").length !== 1 || typeof key !== "string" || !/^[A-Za-z0-9_-]{43}$/.test(key)) {
      showAccessState("请使用专用审核链接", "请使用收到的完整专用审核链接打开此页，即可查看和处理申请。");
      return;
    }
    state.key = key;
    ui.access.hidden = true;
    ui.workspace.hidden = false;
    loadList(0);
  }

  ui.searchForm.addEventListener("submit", (event) => {
    event.preventDefault();
    if (state.reviewing || state.listLoading) return;
    state.query = ui.search.value.trim();
    showNotice("");
    loadList(0);
  });
  ui.refresh.addEventListener("click", () => loadList());
  ui.previous.addEventListener("click", () => loadList(Math.max(0, state.offset - state.limit)));
  ui.next.addEventListener("click", () => loadList(state.offset + state.limit));
  ui.closeDetail.addEventListener("click", () => { if (!state.reviewing) clearDetail(); });
  ui.appFilter.addEventListener("input", renderApps);
  ui.approve.addEventListener("click", () => askReview("approve"));
  ui.reject.addEventListener("click", () => askReview("reject"));
  ui.cancel.addEventListener("click", () => { if (!state.reviewing) closeDialog(); });
  ui.confirm.addEventListener("click", confirmReview);
  ui.dialog.addEventListener("cancel", (event) => {
    if (state.reviewing) event.preventDefault();
    else state.decision = null;
  });
  window.addEventListener("hashchange", startFromLink);
  window.addEventListener("pagehide", () => {
    state.epoch += 1;
    state.key = "";
    for (const controller of requests) controller.abort();
    clearDetail();
    closeDialog();
  });
  window.addEventListener("pageshow", (event) => { if (event.persisted) startFromLink(); });
  startFromLink();
})();
