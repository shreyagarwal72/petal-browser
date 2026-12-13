(() => {
  if (window.top !== window) return;
  let port;
  try { port = browser.runtime.connectNative("ark"); } catch (e) { return; }

  // ---------------------------------------------------------------- theme colour and icon
  //
  // This runs on every page, so it stays off the path to the first paint: the <meta name="theme-color"> tag
  // is read straight away (no layout needed), and the fallback (the page's own background colour, which
  // needs computed style) only once the first frame is out and that style already exists. It used to force
  // a style flush on every page the moment its HTML had been parsed.

  // Turns a named or otherwise exotic CSS colour into rgb(); hex and rgb() go to the app as they are. Done through
  // a detached canvas: no element is added to the page, so its own observers never see one and no style
  // recalculation is forced.
  let cx;
  const norm = (c) => {
    if (!c) return "";
    try {
      cx = cx || document.createElement("canvas").getContext("2d");
      cx.fillStyle = "#010203";
      cx.fillStyle = c;
      const v = String(cx.fillStyle);
      if (v === "#010203" && !/^#?010203$/i.test(c.trim())) return "";
      const m = /^#([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(v);
      return m ? `rgb(${parseInt(m[1], 16)}, ${parseInt(m[2], 16)}, ${parseInt(m[3], 16)})` : v;
    } catch (e) { return ""; }
  };

  const themeTag = () => {
    const m = document.querySelector('meta[name="theme-color"]:not([media])') ||
      [...document.querySelectorAll('meta[name="theme-color"][media]')].find(x => matchMedia(x.media).matches);
    return m && m.content ? m.content.trim() : "";
  };

  const background = () => {
    if (!document.body) return "";
    const bg = getComputedStyle(document.body).backgroundColor;
    if (bg && !bg.startsWith("rgba(0, 0, 0, 0)") && bg !== "transparent") return bg;
    const hb = getComputedStyle(document.documentElement).backgroundColor;
    return hb && !hb.startsWith("rgba(0, 0, 0, 0)") ? hb : "";
  };

  const iconUrl = () => {
    const links = [...document.querySelectorAll('link[rel~="icon"], link[rel="apple-touch-icon"], link[rel="apple-touch-icon-precomposed"]')];
    const best = links.sort((a, b) => {
      const s = (l) => { const z = (l.sizes && l.sizes.value || "").split("x")[0]; return parseInt(z) || (l.rel.includes("apple") ? 180 : 16); };
      return s(b) - s(a);
    })[0];
    return best && best.href && !best.href.endsWith(".svg") ? best.href : "";
  };

  let sent = null;
  const meta = (painted) => {
    let theme = themeTag();
    if (theme && !/^(#|rgb)/i.test(theme)) theme = norm(theme);
    if (!theme) {
      // Without a tag the colour comes from the page itself, which is only worth asking once it has drawn.
      if (!painted) return;
      theme = background();
    }
    const icon = iconUrl();
    const sig = theme + "|" + icon;
    if (sig === sent) return;
    sent = sig;
    port.postMessage({ type: "meta", theme, icon, url: location.href });
  };
  let metaTimer = 0;
  const metaSoon = (ms) => { clearTimeout(metaTimer); metaTimer = setTimeout(() => meta(true), ms); };

  // ---------------------------------------------------------------- article text (summaries, reading mode)

  // Readability-lite: find the element holding the most real paragraph text, then read only that.
  const JUNK = "script,style,noscript,nav,footer,header,aside,form,svg,iframe,button,dialog,[role=navigation],[role=banner],[role=contentinfo],[role=complementary],[aria-hidden=true],.comments,#comments,.related,.share,.newsletter,.cookie,.advert,.ad";
  const linkDensity = (el) => {
    const len = (el.innerText || "").length || 1;
    let l = 0; el.querySelectorAll("a").forEach(a => l += (a.innerText || "").length);
    return l / len;
  };
  const pickRoot = () => {
    const explicit = document.querySelector("article [itemprop=articleBody], [itemprop=articleBody], article, main, [role=main]");
    const scores = new Map();
    document.querySelectorAll("p").forEach(p => {
      const t = (p.innerText || "").trim();
      if (t.length < 60 || linkDensity(p) > 0.5 || p.closest(JUNK)) return;
      const add = (el, w) => { if (el) scores.set(el, (scores.get(el) || 0) + t.length * w); };
      add(p.parentElement, 1); add(p.parentElement && p.parentElement.parentElement, 0.5);
    });
    let best = null, bestScore = 0;
    scores.forEach((v, el) => { if (v > bestScore) { best = el; bestScore = v; } });
    if (explicit && (!best || explicit.contains(best) || (explicit.innerText || "").length < 20000)) {
      const inside = best && explicit.contains(best);
      return inside || !best ? explicit : best;
    }
    return best || explicit || document.body;
  };

  const extract = () => {
    const root = pickRoot();
    const clone = root.cloneNode(true);
    clone.querySelectorAll(JUNK).forEach(n => n.remove());
    const parts = [];
    const h1 = document.querySelector("h1");
    if (h1 && !root.contains(h1)) parts.push(h1.innerText.trim());
    clone.querySelectorAll("h1,h2,h3,h4,p,li,blockquote,pre,figcaption,td").forEach(n => {
      if (n.tagName === "LI" && (n.querySelector("p") || linkDensity(n) > 0.6)) return;
      if (n.tagName === "TD" && (n.innerText || "").length < 30) return;
      const t = (n.innerText || n.textContent || "").replace(/\s+/g, " ").trim();
      if (t.length > 1) parts.push(t);
    });
    let text = parts.join("\n");
    if (text.length < 400) text = (root.innerText || document.body.innerText || "");
    const headings = [...root.querySelectorAll("h1,h2,h3")].map(h => h.innerText.trim()).filter(Boolean).slice(0, 12);
    port.postMessage({ type: "text", text: text.slice(0, 200000), headings, links: document.links.length, lang: document.documentElement.lang || "" });
  };

  // "Browse for me": the organic results on a search engine's page (loaded in a hidden tab), as
  // [{ u, t }]. Result titles are links to other sites with a heading inside or around them; the engine's own
  // links, ads and repeats of a site are left out. An empty list means the page isn't the results yet (a
  // "checking your browser" page that moves on by itself), so the app waits for the next page.
  const serp = () => {
    const own = location.hostname.replace(/^www\./, "").split(".").slice(-2).join(".");
    const seen = new Set();
    const out = [];
    for (const a of document.querySelectorAll("a[href]")) {
      if (out.length >= 10) break;
      let u;
      try { u = new URL(a.href, location.href); } catch (e) { continue; }
      if (!/^https?:$/.test(u.protocol)) continue;
      const host = u.hostname.replace(/^www\./, "");
      if (!host || host.endsWith(own) || seen.has(host)) continue;
      if (a.closest("[class*=ad-],[class*=ads],[data-testid*=ad],[aria-label*=Ad i],nav,header,footer")) continue;
      const h = a.querySelector("h2,h3") || a.closest("h2,h3");
      const titled = h || /result-title|result__a|result-link/.test(a.className || "") || a.getAttribute("data-testid") === "result-title-a";
      if (!titled) continue;
      const t = ((h || a).innerText || "").replace(/\s+/g, " ").trim();
      if (t.length < 4) continue;
      seen.add(host);
      out.push({ u: u.href, t });
    }
    port.postMessage({ type: "serp", links: out });
  };

  // Elements Ark draws over the page start from a clean slate, so the page's own CSS can't restyle them.
  const make = (tag, styles, text) => {
    const el = document.createElement(tag);
    el.style.setProperty("all", "initial", "important");
    for (const k in styles) el.style.setProperty(k, styles[k], "important");
    if (text) el.textContent = text;
    return el;
  };
  const TOP = "2147483646";

  // ---------------------------------------------------------------- reading mode
  //
  // The article alone, over the page: a copy of the element that holds the text, with scripts, styles,
  // navigation and every attribute but links and pictures removed. Its stylesheet is put in by the helper's
  // background page as a user sheet, which beats the page's CSS and isn't subject to its content policy;
  // the inline styles below are the fallback if that ever fails.

  let reader = null;
  let readerCss = false;

  const closeReader = () => {
    if (!reader) return;
    reader.el.remove();
    document.documentElement.style.overflow = reader.overflow;
    reader = null;
    port.postMessage({ type: "reader", on: false });
  };

  const openReader = (m) => {
    const L = (m && m.labels) || {};  // the buttons' names in Ark's language
    const root = pickRoot();
    const clone = root.cloneNode(true);
    clone.querySelectorAll(JUNK + ",link,meta,input,select,textarea,object,embed,canvas,audio,video,template").forEach(n => n.remove());
    // Page furniture that sits inside the article element on many sites: edit links, tab strips, tables of
    // contents, share rows, "related" boxes.
    clone.querySelectorAll("[role=tablist],[role=menu],[role=toolbar],[role=search],.noprint,.navbox,.toc,#toc,[class*=editsection],[class*=share],[class*=social],[class*=related],[class*=newsletter],[class*=promo],[class*=breadcrumb]").forEach(n => n.remove());
    // Lists and boxes that are nearly all links are menus, not prose.
    const words = (n) => (n.textContent || "").replace(/\s+/g, " ").trim().length;
    clone.querySelectorAll("ul,ol,nav,menu").forEach(n => {
      const all = words(n);
      if (!all) { n.remove(); return; }
      let linked = 0; n.querySelectorAll("a").forEach(a => linked += words(a));
      if (linked / all > 0.7 && all < 600) n.remove();
    });
    // Pictures that only load when scrolled to keep their real address in a data attribute.
    clone.querySelectorAll("img").forEach(img => {
      const lazy = img.getAttribute("data-src") || img.getAttribute("data-lazy-src") || img.getAttribute("data-original");
      const src = img.getAttribute("src") || "";
      if (lazy && (!src || src.startsWith("data:"))) img.setAttribute("src", lazy);
      const set = img.getAttribute("data-srcset");
      if (set && !img.getAttribute("srcset")) img.setAttribute("srcset", set);
    });
    clone.querySelectorAll("source").forEach(s => { const set = s.getAttribute("data-srcset"); if (set) s.setAttribute("srcset", set); });
    const KEEP = new Set(["href", "src", "srcset", "sizes", "media", "type", "alt", "title", "colspan", "rowspan", "datetime"]);
    const strip = (n) => { for (const a of [...n.attributes]) if (!KEEP.has(a.name)) n.removeAttribute(a.name); };
    clone.querySelectorAll("*").forEach(strip);
    clone.querySelectorAll("a[href^='javascript:']").forEach(a => a.removeAttribute("href"));

    const text = (clone.textContent || "").replace(/\s+/g, " ").trim();
    if (text.length < 280) { port.postMessage({ type: "reader", on: false, failed: true }); return; }

    const h1 = document.querySelector("h1");
    const title = ((h1 && h1.innerText) || document.title || "").trim();
    const first = clone.querySelector("h1");
    if (first && first.textContent.trim() === title) first.remove();

    let size = (m.size || 100) / 100;
    const el = make("div", {
      position: "fixed", inset: "0", "z-index": TOP, "overflow-y": "auto", "overflow-x": "hidden", display: "block",
      background: m.bg, color: m.fg, "font-family": 'Georgia, "Noto Serif", serif', "font-size": "19px", "line-height": "1.7",
    });
    el.id = "ark-reader";
    const vars = () => {
      el.style.setProperty("--ark-bg", m.bg); el.style.setProperty("--ark-fg", m.fg);
      el.style.setProperty("--ark-accent", m.accent); el.style.setProperty("--ark-size", String(size));
    };
    vars();

    const page = document.createElement("div"); page.className = "ark-page";
    page.style.setProperty("max-width", "680px"); page.style.setProperty("margin", "0 auto"); page.style.setProperty("padding", "72px 22px 120px");
    const site = document.createElement("div"); site.className = "ark-site"; site.textContent = location.hostname.replace(/^www\./, "");
    const head = document.createElement("div"); head.className = "ark-title"; head.textContent = title;
    const body = document.createElement("div"); body.className = "ark-body";
    while (clone.firstChild) body.appendChild(clone.firstChild);
    page.append(site, head, body);

    const bar = document.createElement("div"); bar.className = "ark-bar";
    const button = (label, name, action) => {
      const b = document.createElement("div"); b.className = "ark-btn"; b.textContent = label;
      b.setAttribute("role", "button"); b.setAttribute("aria-label", name);
      b.addEventListener("click", (e) => { e.preventDefault(); e.stopPropagation(); action(); });
      return b;
    };
    const resize = (d) => {
      size = Math.min(1.8, Math.max(0.7, Math.round((size + d) * 10) / 10));
      vars();
      port.postMessage({ type: "readerSize", size: Math.round(size * 100) });
    };
    bar.append(button("A−", L.smaller || "Smaller text", () => resize(-0.1)), button("A+", L.larger || "Larger text", () => resize(0.1)), button("✕", L.close || "Close reading mode", closeReader));
    el.append(bar, page);

    reader = { el, overflow: document.documentElement.style.overflow };
    document.documentElement.style.overflow = "hidden";
    document.documentElement.appendChild(el);
    if (!readerCss) {
      readerCss = true;
      try { browser.runtime.sendMessage({ type: "readerCss" }).catch(() => { readerCss = false; }); } catch (e) { readerCss = false; }
    }
    port.postMessage({ type: "reader", on: true });
  };

  // ---------------------------------------------------------------- hide an element for good
  //
  // Tap something (a cookie banner, a newsletter box, a "related" rail), check the outline, press Hide. The
  // selector goes to the app, which keeps it for the site; from the next visit on it is injected as CSS
  // before the page draws, so the thing never appears at all.

  let picker = null;

  const okName = (s) => s && s.length < 40 && !/\d{3,}/.test(s) && /^[a-zA-Z_][\w-]*$/.test(s);
  const part = (el) => {
    if (el.id && okName(el.id)) return "#" + CSS.escape(el.id);
    let s = el.localName;
    const cls = [...el.classList].filter(okName).slice(0, 3);
    if (cls.length) s += "." + cls.map(c => CSS.escape(c)).join(".");
    return s;
  };
  const unique = (sel) => { try { return document.querySelectorAll(sel).length === 1; } catch (e) { return false; } };
  const selectorFor = (el) => {
    let cur = el, sel = "";
    for (let depth = 0; cur && cur !== document.documentElement && cur !== document.body && depth < 6; depth++) {
      let p = part(cur);
      const par = cur.parentElement;
      if (par && !p.startsWith("#")) {
        let same = 0;
        try { for (const c of par.children) if (c.matches(p)) same++; } catch (e) {}
        if (same > 1) p += ":nth-of-type(" + ([...par.children].filter(c => c.localName === cur.localName).indexOf(cur) + 1) + ")";
      }
      sel = sel ? p + " > " + sel : p;
      if (unique(sel)) return sel;
      cur = par;
    }
    return sel;
  };

  const stopPicker = () => {
    if (!picker) return;
    picker.box.remove(); picker.bar.remove();
    document.removeEventListener("click", picker.onClick, true);
    window.removeEventListener("scroll", picker.onScroll, true);
    picker = null;
    port.postMessage({ type: "picker", on: false });
  };

  const startPicker = (m) => {
    const L = (m && m.labels) || {};  // the bar's texts in Ark's language
    // Colours come from the app's scheme (the bar is an inverse surface, like a snackbar).
    const ACCENT = (m && m.accent) || "#8e3f63", ON_ACCENT = (m && m.onAccent) || "#ffffff";
    const BAR = (m && m.bar) || "#372e31", ON_BAR = (m && m.onBar) || "#fdedef";
    const box = make("div", {
      position: "fixed", "z-index": TOP, "pointer-events": "none", display: "none", "box-sizing": "border-box",
      border: "2px solid " + ACCENT, background: "color-mix(in srgb, " + ACCENT + " 20%, transparent)", "border-radius": "8px",
    });
    const bar = make("div", {
      position: "fixed", "z-index": "2147483647", left: "50%", bottom: "28px", transform: "translateX(-50%)", display: "flex", gap: "8px",
      padding: "8px", "border-radius": "32px", background: BAR, "box-shadow": "0 6px 24px rgba(0,0,0,.4)", "align-items": "center",
      "font-family": "system-ui, sans-serif", "white-space": "nowrap",
    });
    const pill = (label, bg, fg) => make("div", {
      display: "flex", "align-items": "center", "justify-content": "center", "box-sizing": "border-box", "min-height": "48px", "min-width": "48px",
      padding: "0 20px", "border-radius": "24px", background: bg, color: fg,
      "font-family": "system-ui, sans-serif", "font-size": "15px", "font-weight": "600", "line-height": "1", cursor: "pointer",
    }, label);
    const hint = make("div", { display: "block", padding: "12px 12px", color: ON_BAR, "font-family": "system-ui, sans-serif", "font-size": "15px", "line-height": "1" }, L.hint || "Tap what to hide");
    const quiet = "color-mix(in srgb, " + ON_BAR + " 16%, " + BAR + ")";
    const cancel = pill(L.cancel || "Cancel", quiet, ON_BAR);
    const wider = pill(L.wider || "Wider", quiet, ON_BAR);
    const hide = pill(L.hide || "Hide", ACCENT, ON_ACCENT);
    for (const b of [cancel, wider, hide]) b.setAttribute("role", "button");
    wider.style.setProperty("display", "none", "important"); hide.style.setProperty("display", "none", "important");
    bar.append(hint, cancel, wider, hide);

    let target = null;
    const show = (el) => {
      target = el;
      const r = el.getBoundingClientRect();
      box.style.setProperty("display", "block", "important");
      box.style.setProperty("left", r.left + "px", "important"); box.style.setProperty("top", r.top + "px", "important");
      box.style.setProperty("width", r.width + "px", "important"); box.style.setProperty("height", r.height + "px", "important");
      hint.style.setProperty("display", "none", "important");
      wider.style.setProperty("display", "flex", "important"); hide.style.setProperty("display", "flex", "important");
    };
    const onClick = (e) => {
      if (bar.contains(e.target)) return;
      e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation();
      const el = document.elementFromPoint(e.clientX, e.clientY);
      if (!el || el === document.documentElement || el === document.body || el === box) return;
      show(el);
    };
    const onScroll = () => { if (target) show(target); };
    const press = (el, action) => el.addEventListener("click", (e) => { e.preventDefault(); e.stopPropagation(); action(); });
    press(cancel, stopPicker);
    press(wider, () => { const p = target && target.parentElement; if (p && p !== document.body && p !== document.documentElement) show(p); });
    press(hide, () => {
      if (!target) return;
      const selector = selectorFor(target);
      target.style.setProperty("display", "none", "important");
      stopPicker();
      if (selector) port.postMessage({ type: "hidden", selector });
    });

    document.addEventListener("click", onClick, true);
    window.addEventListener("scroll", onScroll, true);
    document.documentElement.append(box, bar);
    picker = { box, bar, onClick, onScroll };
    port.postMessage({ type: "picker", on: true });
  };

  // ---------------------------------------------------------------- messages from the app

  port.onMessage.addListener((m) => {
    if (!m || !m.type) return;
    if (m.type === "zoom") {
      document.documentElement.style.zoom = (m.value && m.value !== 1) ? String(m.value) : "";
    } else if (m.type === "extract") {
      extract();
    } else if (m.type === "serp") {
      serp();
    } else if (m.type === "meta") {
      sent = null; meta(true);
    } else if (m.type === "reader") {
      if (reader) closeReader(); else openReader(m);
    } else if (m.type === "pick") {
      if (picker) stopPicker(); else startPicker(m);
    }
  });

  // ---------------------------------------------------------------- sign-in detection for fire mode
  //
  // A form with a filled-in password being submitted, or a button pressed next to one (sites that sign in
  // with script instead of a real form submit).
  let lastLogin = 0;
  const login = () => {
    const now = Date.now();
    if (now - lastLogin < 3000) return;
    lastLogin = now;
    port.postMessage({ type: "login", url: location.href });
  };
  const filledPassword = (root) => [...(root || document).querySelectorAll('input[type="password"]')].some(i => i.value && i.value.length > 0);
  document.addEventListener("submit", (e) => { if (filledPassword(e.target)) login(); }, true);
  document.addEventListener("click", (e) => {
    const b = e.target && e.target.closest && e.target.closest('button, input[type="submit"], input[type="button"], [role="button"]');
    if (!b || !filledPassword(b.form || document)) return;
    const label = ((b.innerText || b.value || "") + " " + (b.getAttribute("aria-label") || "")).toLowerCase();
    if (/show|hide|reveal|visib|forgot|cancel|back/.test(label)) return;
    const submits = b.tagName === "BUTTON" ? (b.getAttribute("type") || "submit") === "submit" && b.form : b.type === "submit";
    if (submits || /log ?in|sign ?in|continue|next|submit|enter|verify|connexion|anmelden|iniciar|entrar|accedi/.test(label)) login();
  }, true);
  document.addEventListener("keydown", (e) => {
    if (e.key === "Enter" && e.target && e.target.type === "password" && e.target.value) login();
  }, true);

  // ---------------------------------------------------------------- warm the connection a tap is about to use

  // A finger on a link to another site: have the app open the connection while the tap finishes.
  let lastWarm = "";
  document.addEventListener("pointerdown", (e) => {
    const a = e.target && e.target.closest && e.target.closest("a[href]");
    if (!a) return;
    const h = a.href;
    if (!/^https?:/i.test(h) || h === lastWarm) return;
    try { if (new URL(h).origin === location.origin) return; } catch (_) { return; }
    lastWarm = h;
    port.postMessage({ type: "warm", url: h });
  }, { capture: true, passive: true });

  // ---------------------------------------------------------------- start

  meta(false);
  // After the first frame: a frame callback runs just before it is drawn, the timer inside it just after.
  requestAnimationFrame(() => setTimeout(() => meta(true), 0));
  const mo = new MutationObserver(() => metaSoon(400));
  const head = document.head;
  if (head) mo.observe(head, { subtree: true, childList: true, attributes: true, attributeFilter: ["content", "href"] });
  window.addEventListener("load", () => metaSoon(300));
  matchMedia("(prefers-color-scheme: dark)").addEventListener("change", () => metaSoon(0));
})();
