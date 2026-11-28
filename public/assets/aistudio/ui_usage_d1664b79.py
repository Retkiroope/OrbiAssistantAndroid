"""Orbi: the usage window (Claude Pro / API / Gemini / Antigravity / OpenCode limits and costs).
Split out of app.py (24 Nov) so each file stays small.
"""
from datetime import datetime

from PySide6.QtCore import QRectF, Qt
from PySide6.QtGui import QColor, QPainter
from PySide6.QtWidgets import (QDialog, QFrame, QHBoxLayout, QLabel, QPushButton,
                             QScrollArea, QVBoxLayout, QWidget)

import edition
import lang
import usage
from lang import t
from core import save_config
from theme import (BORDER, CARD_HI, TEXT, MUTED, DIM, LIME, AMBER, RED, BLUE,
                   CYAN, STYLE, font, dark_title_bar)


# ---------------------------------------------------------------- formatting helpers
def eur(cfg, usd):
    v = usd * float(cfg.get("usd_to_eur", 0.87))
    if v == 0 or v >= 1:
        return f"€{v:.2f}"
    if v >= 0.01:
        return f"€{v:.3f}"
    return f"€{v:.4f}"


def tokens(n):
    return f"{n / 1e6:.2f}M" if n >= 1e6 else f"{n / 1e3:.1f}k" if n >= 1000 else str(int(n))


FI_DESC = {
    "claude-opus-5-5": "Älykkäin. Paras kysymyksiin, näytön lukemiseen ja vaikeisiin pyyntöihin.",
    "claude-sonnet-5-5": "Lähes yhtä fiksu, noin puolet halvempi.",
    "claude-haiku-5-5": "Nopea ja todella halpa. Hyvä PC-komentoihin ja kevyeen jutteluun.",
}

PRO_DESC = {
    "claude-opus-5-5": (
        "Smartest Claude Code model. Deep reasoning, complex architecture & hard tasks.",
        "Älykkäin Claude Code -malli. Syvällinen päättely, vaikea koodaus ja monimutkaiset tehtävät."
    ),
    "claude-sonnet-5-5": (
        "Fast and intelligent. Balanced reasoning and coding for everyday project work.",
        "Nopea ja älykäs. Tasapainoinen päättely ja koodaus päivittäiseen projektityöhön."
    ),
    "claude-haiku-5-5": (
        "Fastest Claude Code model. Quick edits, single-file fixes and shell commands.",
        "Nopein Claude Code -malli. Nopeat muokkaukset ja kevyet komentotehtävät."
    ),
}


class UsageBar(QWidget):
    """Thin rounded bar for a limit: lime, amber from 75 %, red from 90 %."""

    def __init__(self, used: float):
        super().__init__()
        self.used = max(0.0, min(1.0, used))
        self.setFixedHeight(8)

    def paintEvent(self, _):
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing)
        p.setPen(Qt.NoPen)
        r = QRectF(self.rect())
        p.setBrush(QColor(BORDER))
        p.drawRoundedRect(r, 4, 4)
        if self.used > 0:
            color = RED if self.used >= 0.9 else AMBER if self.used >= 0.75 else LIME
            p.setBrush(QColor(color))
            p.drawRoundedRect(QRectF(r.x(), r.y(), max(8.0, r.width() * self.used), r.height()), 4, 4)


def reset_text(when) -> str:
    """'resets 14:30' today, 'resets Thu 09:00' later."""
    if when is None:
        return ""
    days_fi = ["ma", "ti", "ke", "to", "pe", "la", "su"]
    if when.date() == datetime.now().date():
        at = when.strftime("%H:%M")
    else:
        at = (days_fi[when.weekday()] if lang.is_fi(lang.CFG) else when.strftime("%a")) + when.strftime(" %H:%M")
    return t(f"resets {at}", f"nollautuu {at}")


class UsageDialog(QDialog):
    def __init__(self, parent, cfg, on_model, on_pro_model=None):
        super().__init__(parent)
        self.win = parent
        self.cfg, self.on_model, self.on_pro_model = cfg, on_model, on_pro_model
        self.setWindowTitle(t("Orbi - Usage", "Orbi - Käyttö"))
        self.setStyleSheet(STYLE)
        self.setMinimumWidth(600)
        self.resize(620, 640)

        outer = QVBoxLayout(self)
        outer.setContentsMargins(12, 10, 12, 12)
        outer.setSpacing(8)

        head = QLabel(t("USAGE & LIMITS", "KÄYTTÖ & RAJAT"))
        head.setObjectName("title")
        outer.addWidget(head)

        scroll = QScrollArea()
        self.scroll = scroll
        scroll.setWidgetResizable(True)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        scroll.setStyleSheet("QScrollArea { border: none; background: transparent; }")

        inner = QWidget()
        inner.setStyleSheet("background: transparent;")
        self.lay = QVBoxLayout(inner)
        self.lay.setContentsMargins(2, 2, 8, 2)
        self.lay.setSpacing(8)
        scroll.setWidget(inner)
        outer.addWidget(scroll, 1)

        self._fill()

        # Bottom buttons (split links onto their own row so 5 buttons never crowd the 560px side panel)
        free = edition.free_only(self.cfg)
        if not free:
            links = QHBoxLayout()
            links.setSpacing(6)
            pro = QPushButton("Claude Pro ↗")
            pro.setToolTip("claude.ai/settings/usage")
            pro.clicked.connect(lambda: __import__("webbrowser").open("https://claude.ai/settings/usage"))
            c_bill = QPushButton(t("Claude Billing ↗", "Claude-laskutus ↗"))
            c_bill.setToolTip("console.anthropic.com/settings/billing")
            c_bill.clicked.connect(lambda: __import__("webbrowser").open("https://console.anthropic.com/settings/billing"))
            g_bill = QPushButton(t("Gemini Billing ↗", "Gemini-laskutus ↗"))
            g_bill.setToolTip("aistudio.google.com/app/plan_information")
            g_bill.clicked.connect(lambda: __import__("webbrowser").open("https://aistudio.google.com/app/plan_information"))
            for b in (pro, c_bill, g_bill):
                links.addWidget(b)
            links.addStretch()
            outer.addLayout(links)

        row = QHBoxLayout()
        row.setSpacing(8)
        reset = QPushButton(t("Reset counter", "Nollaa laskuri"))
        reset.setToolTip(t("Clears the API cost and answer counters (not your Pro limits)",
                           "Nollaa API-kulut ja vastauslaskurit (ei Pro-rajoja)"))
        reset.clicked.connect(self._reset)
        close = QPushButton(t("Close", "Sulje"))
        close.setObjectName("primary")
        close.clicked.connect(self.accept)
        row.addWidget(reset)
        row.addStretch()
        row.addWidget(close)
        outer.addLayout(row)

        dark_title_bar(self)

    def _clear(self):
        while self.lay.count():
            item = self.lay.takeAt(0)
            if item.widget():
                w = item.widget()
                w.setParent(None)
                w.deleteLater()
            elif item.layout():
                self._clear_layout(item.layout())

    def _clear_layout(self, lay):
        while lay.count():
            item = lay.takeAt(0)
            if item.widget():
                w = item.widget()
                w.setParent(None)
                w.deleteLater()
            elif item.layout():
                self._clear_layout(item.layout())

    def _card(self, title, color=None):
        f = QFrame()
        f.setObjectName("card")
        v = QVBoxLayout(f)
        v.setContentsMargins(10, 8, 10, 10)
        v.setSpacing(4)
        t = QLabel(title)
        t.setObjectName("title")
        if color:
            t.setStyleSheet(f"color: {color};")
        v.addWidget(t)
        return f, v

    def _row(self, lay, left, right, color=TEXT):
        h = QHBoxLayout()
        a = QLabel(left)
        a.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        b = QLabel(right)
        b.setStyleSheet(f"color: {color}; font-weight: 700; font-size: 12px;")
        h.addWidget(a)
        h.addStretch()
        h.addWidget(b)
        lay.addLayout(h)

    def _model_card(self, model_id, name, desc, tok_count, is_selected, on_click, accent_color, extra_info=""):
        """Uniform selectable model button card across all agent sections."""
        tok_str = f"{tokens(tok_count)} {t('tokens today', 'tokenia tänään')}" if tok_count else t("0 tokens today", "0 tokenia tänään")
        active_mode = getattr(getattr(self.win, "assistant", None), "mode", None) if self.win else None

        # each section has its own colour: the section's AI must be the one Orbi uses now
        is_active_agent = {BLUE: "antigravity", CYAN: "opencode", LIME: "claude_pro", AMBER: "claude"}.get(
            accent_color) == active_mode

        # Only the model really in use is highlighted (user, 24 Nov). Picking another one moves the highlight and
        # the old one goes back to grey. Claude API (amber) keeps a small "selected" mark: it's the model API mode
        # would use, but it isn't highlighted unless API mode is on.
        in_use = is_selected and is_active_agent
        sel_tag = t("  ● IN USE", "  ● KÄYTÖSSÄ") if in_use else \
            t("  · selected", "  · valittu") if (is_selected and accent_color == AMBER) else ""

        extra_str = f"  ·  {extra_info}" if extra_info else ""
        btn = QPushButton(f"{name}{sel_tag}  ·  {tok_str}{extra_str}")
        btn.setToolTip(desc)
        btn.setFocusPolicy(Qt.NoFocus)
        btn.setCursor(Qt.PointingHandCursor)
        if in_use:
            btn.setStyleSheet(
                f"QPushButton {{ text-align: left; padding: 7px 12px; font-weight: 700; font-size: 12px; "
                f"background: #1A2218; border: 1.5px solid {accent_color}; color: {accent_color}; border-radius: 10px; }} "
                f"QPushButton:hover {{ background: #202A1E; }}"
            )
        else:
            btn.setStyleSheet(
                f"QPushButton {{ text-align: left; padding: 7px 12px; font-weight: 500; font-size: 12px; "
                f"background: #161A22; border: 1px solid #242A37; color: {TEXT}; border-radius: 10px; }} "
                f"QPushButton:hover {{ border-color: #3A4357; background: #1C212C; color: #FFFFFF; }}"
            )
        btn.clicked.connect(lambda _=False, mid=model_id: on_click(mid))
        return btn

    def _fill(self):
        free = edition.free_only(self.cfg)
        self._top_summary_tiles()
        if not free:
            self._pro_block()
        self._antigravity_block()
        self._opencode_block()
        if not free:
            self._api_block()

    def _top_summary_tiles(self):
        """Top glanceable cards: Pro 5h used/left, Antigravity tokens, API cost today, and total tokens today."""
        lim = usage.pro_limits()
        five = (lim or {}).get("windows", {}).get("five_hour")
        pro_pct = f"{round(five['used'] * 100)} %" if five is not None else "–"
        if five and five.get("resets"):
            pro_sub = reset_text(five["resets"])
        elif five and five.get("was_reset"):
            pro_sub = t(f"reset {five['was_reset']:%H:%M}, not used since", f"nollautui {five['was_reset']:%H:%M}, ei käytetty sen jälkeen")
        else:
            pro_sub = t("no Pro answers yet", "ei vielä Pro-vastauksia")

        ps = usage.summary("claude")
        today_cost = eur(self.cfg, ps["today"]["usd"])

        ag_today = usage.antigravity_today()
        ag_tokens = sum(d.get("input", 0) + d.get("output", 0) for d in ag_today.values())

        gem_today = usage.gemini_today()
        gem_tokens = sum(d.get("input", 0) + d.get("output", 0) for d in gem_today.values())
        api_tokens = ps["today"]["input"] + ps["today"]["output"] + ps["today"]["cache_read"] + ps["today"]["cache_write"]

        pro_today = usage.pro_models_today()
        pro_tokens = sum(d.get("input", 0) + d.get("output", 0) for d in pro_today.values())

        opc_today = usage.opencode_today()
        opc_tokens = sum(d.get("input", 0) + d.get("output", 0) for d in opc_today.values())

        all_tokens = tokens(ag_tokens + gem_tokens + api_tokens + pro_tokens + opc_tokens)

        tiles = QHBoxLayout()
        tiles.setSpacing(8)
        items = [
            (t("ANTIGRAVITY", "ANTIGRAVITY"), f"{tokens(ag_tokens)}", t("tokens today", "tokenia tänään"), BLUE),
            (t("OPENCODE", "OPENCODE"), f"{tokens(opc_tokens)}", t("tokens today", "tokenia tänään"), CYAN),
            (t("ALL TODAY", "KAIKKI TÄNÄÄN"), all_tokens, t("across all models", "kaikki mallit"), TEXT),
        ]
        if not edition.free_only(self.cfg):
            items = [
                (t("PRO SESSION", "PRO-JAKSO"), pro_pct, pro_sub, LIME),
                items[0],
                (t("API TODAY", "API TÄNÄÄN"), today_cost, f"{tokens(api_tokens)} tokens", AMBER),
                items[2],
            ]
        for label, val, sub, col in items:
            f, v = self._card(label)
            big = QLabel(val)
            big.setFont(font(15, 800))
            big.setStyleSheet(f"color: {col};")
            sub_lbl = QLabel(sub)
            sub_lbl.setStyleSheet(f"color: {MUTED}; font-size: 11px;")
            sub_lbl.setWordWrap(True)
            v.addWidget(big)
            v.addWidget(sub_lbl)
            tiles.addWidget(f)
        self.lay.addLayout(tiles)

    def _pro_block(self):
        """Claude Pro: exact rate-limit usages, token counter, and selectable models matching OpenCode/Antigravity."""
        from brain_claude_pro import PRO_MODELS
        f, v = self._card(t("CLAUDE PRO  ·  your subscription", "CLAUDE PRO  ·  tilauksesi"), LIME)

        lim = usage.pro_limits()
        names = {k: t(en, fi) for k, en, fi in usage.PRO_WINDOWS}
        if lim and lim.get("windows"):
            order = [k for k, _, _ in usage.PRO_WINDOWS]
            for key in sorted(lim["windows"], key=lambda k: order.index(k) if k in order else 99):
                w = lim["windows"][key]
                pct = round(w["used"] * 100)
                color = RED if pct >= 90 else AMBER if pct >= 75 else TEXT
                right = f"{pct} %" + (f"   ·   {reset_text(w['resets'])}" if w.get("resets") else
                                      t(f"   ·   reset {w['was_reset']:%H:%M} (next answer updates)",
                                        f"   ·   nollautui {w['was_reset']:%H:%M} (päivittyy seur. vastauksesta)")
                                      if w.get("was_reset") else "")
                self._row(v, names.get(key, key), right, color)
                v.addWidget(UsageBar(w["used"]))
            if lim.get("seen"):
                self._row(v, t("Last read from Claude", "Luettu Claudelta viimeksi"), lim["seen"][11:16], MUTED)
        else:
            self._row(v, t("5-hour session", "5 tunnin jakso"),
                      t("shown after the first Claude Pro answer", "näkyy ensimmäisen Claude Pro -vastauksen jälkeen"), MUTED)

        pro_today = usage.pro_models_today()
        pro_tokens = sum(d.get("input", 0) + d.get("output", 0) for d in pro_today.values())
        self._row(v, t("Tokens today", "Tokenit tänään"), f"{tokens(pro_tokens)} {t('tokens', 'tokenia')}", LIME)

        cur_pro = self.cfg.get("claude_pro_model", "claude-opus-5-5")     # same default as the AI menu
        if cur_pro == "default":
            cur_pro = "claude-opus-5-5"

        for model_id, name in PRO_MODELS:
            d = pro_today.get(model_id, {})
            tok = d.get("input", 0) + d.get("output", 0)
            desc_en, desc_fi = PRO_DESC.get(model_id, ("Claude Code reasoning and editing model.", "Claude Code -päättely- ja muokkausmalli."))
            desc = t(desc_en, desc_fi)
            is_cur = model_id == cur_pro
            btn = self._model_card(model_id, name, desc, tok, is_cur, self._pick_pro, LIME)
            v.addWidget(btn)

        self.lay.addWidget(f)

    def _antigravity_block(self):
        """Antigravity: identical layout to OpenCode & Claude Pro (capacity, tokens today, selectable models)."""
        from brain_antigravity import models_for_plan, is_paid_plan, DEFAULT_MODEL
        paid = is_paid_plan(self.cfg)
        title = (t("ANTIGRAVITY  ·  Subscription (Paid)", "ANTIGRAVITY  ·  Tilaus (Maksullinen)") if paid
                 else t("ANTIGRAVITY  ·  Google sign-in, free", "ANTIGRAVITY  ·  Google-kirjautuminen, ilmainen"))
        f, v = self._card(title, BLUE)
        # (Free / All models is chosen in Settings > AI MODELS; the old Paid / Free toggle here is gone, user 25 Nov)

        today = usage.antigravity_today()
        busy_times = [d["busy_at"] for d in today.values() if d.get("busy_at")]
        last_busy = busy_times[-1] if busy_times else None
        ag_tokens = sum(d.get("input", 0) + d.get("output", 0) for d in today.values())
        cap_status = t(f"Google busy at {last_busy}", f"Google varattu klo {last_busy}") if last_busy else \
            t("No busy errors today", "Ei ruuhkavirheitä tänään")
        self._row(v, cap_status, f"{tokens(ag_tokens)} {t('tokens today', 'tokenia tänään')}", AMBER if last_busy else BLUE)

        cur_ag = self.cfg.get("antigravity_model") or DEFAULT_MODEL

        for model_id, name, desc in models_for_plan(self.cfg):
            d = today.get(model_id, {"input": 0, "output": 0})
            tok = d.get("input", 0) + d.get("output", 0)
            busy = d.get("busy_at")
            extra = t(f"busy at {busy}", f"varattu klo {busy}") if busy else ""
            is_cur = model_id == cur_ag
            btn = self._model_card(model_id, name, desc, tok, is_cur, self._pick_antigravity, BLUE, extra_info=extra)
            v.addWidget(btn)

        self.lay.addWidget(f)

    def _opencode_block(self):
        """OpenCode: identical layout (zero cost status, tokens today, selectable models)."""
        from brain_opencode import MODELS as OPC_MODELS, DEFAULT_MODEL as OPC_DEFAULT
        f, v = self._card(t("OPENCODE  ·  free models, no cost", "OPENCODE  ·  ilmaiset mallit, ei kuluja"), CYAN)

        today = usage.opencode_today()
        opc_tokens = sum(d.get("input", 0) + d.get("output", 0) for d in today.values())
        self._row(v, t("Tokens today", "Tokenit tänään"), f"{tokens(opc_tokens)} {t('tokens', 'tokenia')}", CYAN)

        cur_opc = self.cfg.get("opencode_model") or OPC_DEFAULT

        for m_id, name, desc in OPC_MODELS:
            d = today.get(m_id, {"input": 0, "output": 0})
            tok = d.get("input", 0) + d.get("output", 0)
            is_cur = m_id == cur_opc
            btn = self._model_card(m_id, name, desc, tok, is_cur, self._pick_opencode, CYAN)
            v.addWidget(btn)

        self.lay.addWidget(f)

    def _api_block(self):
        """Claude API: Chat & PC Commands, cost estimate, tokens today, selectable models."""
        ps = usage.summary("claude")
        n = max(1, ps["all"]["requests"])
        avg = {k: ps["all"][k] / n for k in ("input", "output", "cache_read", "cache_write")} if ps["all"]["requests"] \
            else {"input": 600, "output": 150, "cache_read": 4000, "cache_write": 300}

        f, v = self._card(t("CLAUDE API  ·  credits, pay per use", "CLAUDE API  ·  krediitit, maksu käytön mukaan"), AMBER)

        api_tokens = ps["today"]["input"] + ps["today"]["output"] + ps["today"]["cache_read"] + ps["today"]["cache_write"]
        today_cost = eur(self.cfg, ps["today"]["usd"])
        self._row(v, t("Tokens & Cost today", "Tokenit & kulut tänään"),
                  f"{tokens(api_tokens)} {t('tokens', 'tokenia')}   ·   {today_cost}", AMBER)

        current_claude = self.cfg.get("claude_model", "claude-opus-5-5")
        claude_today = usage.claude_models_today()

        for model_id, name, desc in usage.MODELS:
            pi, po, pr, pw = usage.price_for(model_id)
            est = (avg["input"] * pi + avg["output"] * po + avg["cache_read"] * pr + avg["cache_write"] * pw) / 1e6
            is_cur = model_id == current_claude
            m_usage = claude_today.get(model_id, {})
            m_tok = m_usage.get("input", 0) + m_usage.get("output", 0)
            extra = f"≈ {eur(self.cfg, est)} {t('per request', 'per pyyntö')}"
            btn = self._model_card(model_id, name, t(desc, FI_DESC.get(model_id, desc)), m_tok, is_cur, self._pick, AMBER, extra_info=extra)
            v.addWidget(btn)

        self.lay.addWidget(f)

    def _reload(self):
        from PySide6.QtCore import QTimer
        bar = self.scroll.verticalScrollBar()
        pos = bar.value()
        self._clear()
        self._fill()
        QTimer.singleShot(0, self, lambda p=pos: self.scroll.verticalScrollBar().setValue(p))

    def _pick_pro(self, model_id):
        self.cfg["claude_pro_model"] = model_id
        save_config(self.cfg)
        if self.on_pro_model:
            self.on_pro_model(model_id)
        if self.win is not None:
            if hasattr(self.win, "_set_pro_model"):
                self.win._set_pro_model(model_id)
            elif hasattr(self.win, "_refresh_mode"):
                self.win._refresh_mode()
        self._reload()

    def _pick(self, model_id):
        self.cfg["claude_model"] = model_id
        save_config(self.cfg)
        self.on_model(model_id)
        if self.win is not None:
            if hasattr(self.win, "_set_claude_api_model"):
                self.win._set_claude_api_model(model_id)
            elif hasattr(self.win, "_choose_mode"):
                self.win._choose_mode("claude")
            elif hasattr(self.win, "_refresh_mode"):
                self.win._refresh_mode()
        self._reload()

    def _pick_opencode(self, model_id):
        self.cfg["opencode_model"] = model_id
        save_config(self.cfg)
        if self.win is not None:
            if hasattr(self.win, "_set_opencode_model"):
                self.win._set_opencode_model(model_id)
            elif hasattr(self.win, "_refresh_mode"):
                self.win._refresh_mode()
        self._reload()

    def _pick_gemini(self, model_id):
        if self.cfg.get("gemini_model") != model_id:
            self.cfg["gemini_model"] = model_id
            save_config(self.cfg)
        self._reload()
        if self.win is not None and hasattr(self.win, "_refresh_mode"):
            self.win._refresh_mode()

    def _pick_antigravity(self, model_id):
        self.cfg["antigravity_model"] = model_id
        save_config(self.cfg)
        if self.win is not None:
            if hasattr(self.win, "_set_antigravity_model"):
                self.win._set_antigravity_model(model_id)
            elif hasattr(self.win, "_refresh_mode"):
                self.win._refresh_mode()
        self._reload()

    def _reset(self):
        usage.reset()
        self._reload()
        if self.win is not None and hasattr(self.win, "refresh_usage"):
            self.win.refresh_usage()

# ORBI_USAGE_VISUAL_UPGRADE
try:
    import ui_usage_upgrade as _orbi_use_u
    _orbi_use_u.install_usage_visual_upgrade(UsageDialog, UsageBar)
except Exception as _ue:
    print(f'  (usage visual upgrade skipped: {_ue})')
