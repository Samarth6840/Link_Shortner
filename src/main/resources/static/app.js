const STORAGE_KEY = "linkpulse.recentLinks";
const MAX_HISTORY = 10;

const shortenForm = document.getElementById("shorten-form");
const urlInput = document.getElementById("url-input");
const shortenBtn = document.getElementById("shorten-btn");
const shortenError = document.getElementById("shorten-error");
const shortenResult = document.getElementById("shorten-result");
const resultShortUrl = document.getElementById("result-short-url");
const resultShortCode = document.getElementById("result-short-code");
const resultOriginalUrl = document.getElementById("result-original-url");
const copyBtn = document.getElementById("copy-btn");
const inspectCreatedBtn = document.getElementById("inspect-created-btn");

const analyticsForm = document.getElementById("analytics-form");
const codeInput = document.getElementById("code-input");
const analyticsBtn = document.getElementById("analytics-btn");
const refreshAnalyticsBtn = document.getElementById("refresh-analytics-btn");
const analyticsError = document.getElementById("analytics-error");
const analyticsResult = document.getElementById("analytics-result");
const analyticsCode = document.getElementById("analytics-code");
const analyticsTotal = document.getElementById("analytics-total");
const clicksEmpty = document.getElementById("clicks-empty");
const clicksTableWrap = document.getElementById("clicks-table-wrap");
const clicksTbody = document.getElementById("clicks-tbody");

const historyEmpty = document.getElementById("history-empty");
const historyList = document.getElementById("history-list");
const clearHistoryBtn = document.getElementById("clear-history-btn");

let currentShortUrl = "";
let currentShortCode = "";
let activeAnalyticsCode = "";

function extractShortCode(rawValue) {
    const trimmed = rawValue.trim();
    if (!trimmed) {
        return "";
    }
    try {
        const parsed = new URL(trimmed);
        const segment = parsed.pathname.replace(/^\/+|\/+$/g, "");
        return segment.split("/").pop() || "";
    } catch {
        return trimmed.replace(/^\/+|\/+$/g, "");
    }
}

function showError(el, message) {
    el.textContent = message;
    el.classList.remove("hidden");
}

function clearError(el) {
    el.textContent = "";
    el.classList.add("hidden");
}

function formatTimestamp(isoString) {
    if (!isoString) {
        return "—";
    }
    const date = new Date(isoString);
    if (Number.isNaN(date.getTime())) {
        return isoString;
    }
    return date.toLocaleString();
}

async function parseErrorMessage(response, fallback) {
    try {
        const data = await response.json();
        return data.message || fallback;
    } catch {
        return fallback;
    }
}

function loadHistory() {
    try {
        const raw = localStorage.getItem(STORAGE_KEY);
        const parsed = raw ? JSON.parse(raw) : [];
        return Array.isArray(parsed) ? parsed : [];
    } catch {
        return [];
    }
}

function saveToHistory(entry) {
    const items = loadHistory().filter((item) => item.shortCode !== entry.shortCode);
    items.unshift(entry);
    localStorage.setItem(STORAGE_KEY, JSON.stringify(items.slice(0, MAX_HISTORY)));
    renderHistory();
}

function renderHistory() {
    const items = loadHistory();
    historyList.innerHTML = "";

    if (items.length === 0) {
        historyEmpty.classList.remove("hidden");
        historyList.classList.add("hidden");
        clearHistoryBtn.classList.add("hidden");
        return;
    }

    historyEmpty.classList.add("hidden");
    historyList.classList.remove("hidden");
    clearHistoryBtn.classList.remove("hidden");

    items.forEach((item) => {
        const li = document.createElement("li");
        li.className = "history-item";

        const urlsDiv = document.createElement("div");
        urlsDiv.className = "history-urls";

        const link = document.createElement("a");
        link.className = "short-link";
        link.href = item.shortUrl;
        link.target = "_blank";
        link.rel = "noopener noreferrer";
        link.textContent = item.shortUrl;

        const orig = document.createElement("span");
        orig.className = "history-original truncate";
        orig.textContent = item.originalUrl;
        orig.title = item.originalUrl;

        urlsDiv.append(link, orig);

        const actionsDiv = document.createElement("div");
        actionsDiv.className = "history-actions";

        const copyItemBtn = document.createElement("button");
        copyItemBtn.type = "button";
        copyItemBtn.className = "btn btn-secondary";
        copyItemBtn.textContent = "Copy";
        copyItemBtn.addEventListener("click", () => copyText(item.shortUrl, copyItemBtn));

        const statsBtn = document.createElement("button");
        statsBtn.type = "button";
        statsBtn.className = "btn btn-secondary";
        statsBtn.textContent = "Analytics";
        statsBtn.addEventListener("click", () => {
            codeInput.value = item.shortCode;
            fetchAnalytics(item.shortCode);
        });

        actionsDiv.append(copyItemBtn, statsBtn);
        li.append(urlsDiv, actionsDiv);
        historyList.appendChild(li);
    });
}

async function copyText(text, button) {
    if (!text) {
        return;
    }
    try {
        await navigator.clipboard.writeText(text);
        const prev = button.textContent;
        button.textContent = "Copied!";
        setTimeout(() => {
            button.textContent = prev;
        }, 1500);
    } catch {
        button.textContent = "Copy failed";
    }
}

async function handleShorten(event) {
    event.preventDefault();
    clearError(shortenError);

    const url = urlInput.value.trim();
    if (!url) {
        showError(shortenError, "Please enter a URL to shorten.");
        return;
    }

    shortenBtn.disabled = true;
    shortenBtn.textContent = "Shortening...";

    try {
        const response = await fetch("/api/urls", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ url })
        });

        if (!response.ok) {
            const msg = await parseErrorMessage(response, "Could not shorten URL.");
            showError(shortenError, msg);
            return;
        }

        const data = await response.json();
        currentShortUrl = data.shortUrl;
        currentShortCode = data.shortCode;

        resultShortUrl.href = data.shortUrl;
        resultShortUrl.textContent = data.shortUrl;
        resultShortCode.textContent = data.shortCode;
        resultOriginalUrl.textContent = data.originalUrl;
        shortenResult.classList.remove("hidden");

        saveToHistory(data);
        urlInput.value = "";
    } catch {
        showError(shortenError, "Network error while contacting LinkPulse server.");
    } finally {
        shortenBtn.disabled = false;
        shortenBtn.textContent = "Shorten";
    }
}

async function fetchAnalytics(shortCode) {
    clearError(analyticsError);

    if (!shortCode) {
        showError(analyticsError, "Please enter a short code or short URL.");
        return;
    }

    analyticsBtn.disabled = true;
    analyticsBtn.textContent = "Loading...";

    try {
        const response = await fetch(`/api/urls/${encodeURIComponent(shortCode)}/analytics`);
        if (!response.ok) {
            analyticsResult.classList.add("hidden");
            refreshAnalyticsBtn.classList.add("hidden");
            const msg = await parseErrorMessage(response, "Analytics not found.");
            showError(analyticsError, msg);
            return;
        }

        const data = await response.json();
        activeAnalyticsCode = data.shortCode;
        analyticsCode.textContent = data.shortCode;
        analyticsTotal.textContent = String(data.totalClicks ?? 0);

        clicksTbody.innerHTML = "";
        const clicks = Array.isArray(data.recentClicks) ? data.recentClicks : [];

        if (clicks.length === 0) {
            clicksEmpty.classList.remove("hidden");
            clicksTableWrap.classList.add("hidden");
        } else {
            clicksEmpty.classList.add("hidden");
            clicksTableWrap.classList.remove("hidden");

            clicks.forEach((click) => {
                const row = document.createElement("tr");

                const timeCell = document.createElement("td");
                timeCell.textContent = formatTimestamp(click.clickedAt);

                const refCell = document.createElement("td");
                refCell.textContent = click.referrer || "Direct";

                const uaCell = document.createElement("td");
                uaCell.className = "ua-cell";
                uaCell.textContent = click.userAgent || "—";

                row.append(timeCell, refCell, uaCell);
                clicksTbody.appendChild(row);
            });
        }

        analyticsResult.classList.remove("hidden");
        refreshAnalyticsBtn.classList.remove("hidden");
    } catch {
        showError(analyticsError, "Network error while fetching analytics.");
    } finally {
        analyticsBtn.disabled = false;
        analyticsBtn.textContent = "Inspect";
    }
}

shortenForm.addEventListener("submit", handleShorten);
copyBtn.addEventListener("click", () => copyText(currentShortUrl, copyBtn));
inspectCreatedBtn.addEventListener("click", () => {
    if (currentShortCode) {
        codeInput.value = currentShortCode;
        fetchAnalytics(currentShortCode);
    }
});

analyticsForm.addEventListener("submit", (event) => {
    event.preventDefault();
    const code = extractShortCode(codeInput.value);
    fetchAnalytics(code);
});

refreshAnalyticsBtn.addEventListener("click", () => {
    if (activeAnalyticsCode) {
        fetchAnalytics(activeAnalyticsCode);
    }
});

clearHistoryBtn.addEventListener("click", () => {
    localStorage.removeItem(STORAGE_KEY);
    renderHistory();
});

renderHistory();
