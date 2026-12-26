(() => {
    "use strict";

    const REFRESH_DELAY = 200;
    const FIRST_RETRY = 5000;
    const LONGEST_RETRY = 60000;

    const page = document.querySelector("[data-events]");
    const announcer = document.querySelector("[data-announcer]");
    const connection = document.querySelector("[data-connection]");

    function normalized(element) {
        const copy = element.cloneNode(true);
        copy.querySelectorAll('input[name="_csrf"]').forEach((input) => input.removeAttribute("value"));
        copy.querySelectorAll("details").forEach((details) => details.removeAttribute("open"));
        copy.querySelectorAll("[data-held]").forEach((note) => { note.hidden = true; });
        copy.querySelectorAll("button").forEach((button) => button.removeAttribute("disabled"));
        return copy.outerHTML;
    }

    function holdsTyping(element) {
        return Array.from(element.querySelectorAll("textarea, input:not([type=hidden])"))
            .some((field) => field === document.activeElement || field.value.trim() !== "");
    }

    function replace(current, incoming) {
        const opened = Array.from(current.querySelectorAll("details[open][id]"), (details) => details.id);
        const focused = current.contains(document.activeElement) ? document.activeElement.id : "";
        const fresh = document.importNode(incoming, true);
        current.replaceWith(fresh);
        opened.forEach((id) => document.getElementById(id)?.setAttribute("open", ""));
        if (focused) {
            document.getElementById(focused)?.focus({ preventScroll: true });
        }
        return fresh;
    }

    function apply(html) {
        const received = new DOMParser().parseFromString(html, "text/html");
        const changes = [];
        received.querySelectorAll("[data-live]").forEach((incoming) => {
            const current = page.querySelector(`[data-live="${CSS.escape(incoming.dataset.live)}"]`);
            if (!current || normalized(current) === normalized(incoming)) {
                return;
            }
            if (holdsTyping(current)) {
                if (current.dataset.kind !== incoming.dataset.kind) {
                    current.querySelectorAll("[data-held]").forEach((note) => { note.hidden = false; });
                }
                return;
            }
            const before = current.dataset.state;
            replace(current, incoming);
            if (incoming.dataset.state && incoming.dataset.state !== before) {
                changes.push(`${incoming.dataset.name}: ${incoming.dataset.state}`);
            }
        });
        if (changes.length > 0 && announcer) {
            announcer.textContent = changes.join(". ");
        }
    }

    function live() {
        let source = null;
        let lastId = "";
        let retry = FIRST_RETRY;
        let retryTimer = 0;
        let refreshTimer = 0;
        let loading = false;
        let again = false;

        function show(connected) {
            connection.hidden = false;
            connection.classList.toggle("offline", !connected);
            connection.textContent = connected ? connection.dataset.liveText : connection.dataset.lostText;
        }

        async function refresh() {
            if (loading) {
                again = true;
                return;
            }
            loading = true;
            try {
                const response = await fetch(page.dataset.fragment, {
                    headers: { "X-Requested-With": "XMLHttpRequest" },
                    cache: "no-store",
                });
                if (response.redirected || response.status === 401) {
                    disconnect();
                    show(false);
                    if (!holdsTyping(page)) {
                        window.location.reload();
                    }
                    return;
                }
                if (response.ok) {
                    apply(await response.text());
                }
            } catch (failure) {
                show(false);
            } finally {
                loading = false;
                if (again) {
                    again = false;
                    schedule();
                }
            }
        }

        function schedule() {
            clearTimeout(refreshTimer);
            refreshTimer = setTimeout(refresh, REFRESH_DELAY);
        }

        function disconnect() {
            clearTimeout(retryTimer);
            if (source) {
                source.close();
                source = null;
            }
        }

        function connect() {
            disconnect();
            const url = new URL(page.dataset.events, window.location.href);
            if (lastId) {
                url.searchParams.set("after", lastId);
            }
            source = new EventSource(url);
            source.addEventListener("ready", () => {
                retry = FIRST_RETRY;
                show(true);
                schedule();
            });
            source.addEventListener("run", (event) => {
                lastId = event.lastEventId;
                schedule();
            });
            source.addEventListener("error", () => {
                show(false);
                if (source && source.readyState === EventSource.CLOSED) {
                    source = null;
                    retryTimer = setTimeout(connect, retry);
                    retry = Math.min(retry * 2, LONGEST_RETRY);
                    schedule();
                }
            });
        }

        document.addEventListener("visibilitychange", () => (document.hidden ? disconnect() : connect()));
        window.addEventListener("pagehide", disconnect);
        window.addEventListener("pageshow", (event) => {
            if (event.persisted) {
                connect();
            }
        });
        if (!document.hidden) {
            connect();
        }
    }

    document.addEventListener("submit", (event) => {
        if (event.defaultPrevented) {
            return;
        }
        const button = event.submitter;
        if (button instanceof HTMLButtonElement) {
            setTimeout(() => {
                button.disabled = true;
                if (button.dataset.busy) {
                    button.dataset.idle = button.textContent;
                    button.textContent = button.dataset.busy;
                }
            }, 0);
        }
    });

    window.addEventListener("pageshow", () => {
        document.querySelectorAll("button:disabled").forEach((button) => {
            button.disabled = false;
            if (button.dataset.idle) {
                button.textContent = button.dataset.idle;
            }
        });
    });

    document.addEventListener("change", (event) => {
        const field = event.target;
        if (field instanceof HTMLInputElement && field.dataset.maxBytes) {
            const file = field.files[0];
            field.setCustomValidity(file && file.size > Number(field.dataset.maxBytes) ? field.dataset.tooLarge : "");
            field.reportValidity();
        }
    });

    if (page) {
        live();
    }
})();
