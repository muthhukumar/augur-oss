"""Augur M0 screens. Every frame is 412 x 915 dp, absolutely laid out in dp (1 CSS px = 1 dp).

Home is bottom-anchored so the prediction row, dock and search never move:
  nav handle 891-915 · search 827-875 · dock 747-819 (icons 755-811) · row tray 619-731
  card 535-607 (when present) · widget stack above (max 220) · mode chip above the widget.
Top third of the screen ends at y = 305.
"""
from html import escape as e

from icons import APPS, DOCK, glyph, app_icon, label

W, H = 412, 915
TOP_THIRD = 305
NAV_TOP = 891
SEARCH_Y, SEARCH_H = 827, 48
DOCK_Y, DOCK_H = 747, 72
TRAY_Y, TRAY_H = 619, 112
CARD_Y, CARD_H = 535, 72
WB_CARD, WB_NOCARD = 507, 591  # widget bottom with / without a card
KB_TOP = 639                   # keyboard top (keyboard 252 + nav 24)
FIELD_Y = 583                  # search field pill top on the search screen

# Primary controls, for the approval-gate check (name, top, bottom)
PRIMARY = [("Prediction row", TRAY_Y, TRAY_Y + TRAY_H), ("Dock", DOCK_Y, DOCK_Y + DOCK_H),
           ("Search bar", SEARCH_Y, SEARCH_Y + SEARCH_H)]


def st(**kw):
    return ";".join(f"{k.replace('_', '-')}:{v}px" if isinstance(v, (int, float)) else f"{k.replace('_', '-')}:{v}"
                    for k, v in kw.items())


# ------------------------------------------------------------------ system chrome

def status_bar(time, home=True):
    cls = "sb ht" if home else "sb"
    sig = ('<svg width="16" height="12" viewBox="0 0 16 12" aria-hidden="true"><path d="M1 11h2V8H1zM5 11h2V6H5zM9 11h2V3H9zM13 11h2V0h-2z" fill="currentColor"/></svg>')
    wifi = ('<svg width="16" height="12" viewBox="0 0 16 12" aria-hidden="true"><path d="M8 12 0 3.5a11.5 11.5 0 0 1 16 0z" fill="currentColor"/></svg>')
    bat = ('<svg width="22" height="12" viewBox="0 0 22 12" aria-hidden="true"><rect x=".5" y=".5" width="18" height="11" rx="3" fill="none" stroke="currentColor" opacity=".55"/>'
           '<rect x="2" y="2" width="12" height="8" rx="1.5" fill="currentColor"/><path d="M20 4v4" stroke="currentColor" stroke-width="1.5" opacity=".55"/></svg>')
    return f'<div class="{cls}"><span class="sbt">{e(time)}</span><span class="sbi">{sig}{wifi}{bat}</span></div>'


def nav_handle(home=True):
    return f'<div class="navh{" on-home" if home else ""}"></div>'


def wallpaper():
    return ('<div class="wp"><div class="wp-sun"></div>'
            '<svg width="412" height="640" viewBox="0 0 412 640" style="position:absolute;left:0;top:275px" aria-hidden="true">'
            '<path d="M0 150C70 92 140 120 214 98S350 40 412 78V640H0Z" fill="var(--wp-h1)"/>'
            '<path d="M0 250c90-58 190-12 280-52s100-30 132-20V640H0Z" fill="var(--wp-h2)"/>'
            '<path d="M0 360c110-40 230 10 412-40V640H0Z" fill="var(--wp-h3)"/></svg></div>'
            '<div class="hscrim"></div>')


# ------------------------------------------------------------------ home pieces

def chip(text, icon=None, focus=None, y=0):
    ic = glyph(icon, 16) if icon else ""
    fc = (f'<span class="chip-sep"></span>{glyph("focus", 16)}<span>{e(focus)}</span>' if focus else "")
    return f'<div class="abs chip glass ht" style="{st(left=16, top=y)}">{ic}<span>{e(text)}</span>{fc}</div>'


def slot(s, i):
    if s is None:
        return ""
    x = i * 95
    if isinstance(s, str):
        s = {"key": s}
    lab = s.get("label") or label(s["key"])
    icon = app_icon(s["key"], 56, badge=s.get("badge"), initial=s.get("initial"), color=s.get("color"), glyph_=s.get("glyph"))
    cls = "slot" + (" xfade" if s.get("xfade") else "")
    return (f'<div class="abs {cls}" style="{st(left=x, top=12, width=95)}">{icon}'
            f'<span class="slab t-caption">{e(lab)}</span></div>')


def tray(row, page=0):
    slots = "".join(slot(s, i) for i, s in enumerate(row))
    dots = "".join(f'<i class="{"on" if p == page else ""}"></i>' for p in range(2))
    return (f'<div class="abs tray glass" style="{st(left=16, top=TRAY_Y, width=380, height=TRAY_H)}" '
            f'aria-label="Suggested apps">{slots}<div class="pdots">{dots}</div></div>')


def dock(keys=DOCK):
    icons = "".join(f'<div class="abs dslot" style="{st(left=16 + 76 * i, top=DOCK_Y, width=76, height=DOCK_H)}">'
                    f'{app_icon(k, 56)}</div>' if k else "" for i, k in enumerate(keys))
    return icons


def search_pill():
    return (f'<div class="abs spill glass" style="{st(left=16, top=SEARCH_Y, width=380, height=SEARCH_H)}">'
            f'{glyph("search", 20)}<span>Search</span></div>')


def stack_dots(n, active, y):
    d = "".join(f'<i class="{"on" if k == active else ""}"></i>' for k in range(n))
    return f'<div class="abs sdots" style="{st(left=16, top=y, width=380, height=16)}">{d}</div>'


def home(time, *, row, chip_=None, widget=None, dots=(3, 0), pinned=None, card=None, page=0, overlay="", empty_stack=False):
    wb = WB_CARD if card else WB_NOCARD
    out = [wallpaper(), status_bar(time, True)]
    top = wb
    if widget:
        whtml, h = widget
        top = wb - h
        pin = (f'<div class="pinb glass ht">{glyph("pushpin", 14)}<span>Pinned · {pinned}</span></div>' if pinned else "")
        out.append(f'<div class="abs wslot" style="{st(left=16, top=top, width=380, height=h)}">{whtml}{pin}</div>')
        out.append(stack_dots(dots[0], dots[1], wb + 4))
    elif empty_stack:
        h = 96
        top = wb - h
        out.append(f'<div class="abs wempty ht" style="{st(left=16, top=top, width=380, height=h)}">'
                   f'{glyph("plus", 20)}<div><b>Add a widget</b><span>Long-press here. Augur shows the one you need most.</span></div></div>')
    if chip_:
        out.append(chip(chip_[0], chip_[1], chip_[2] if len(chip_) > 2 else None, y=top - 8 - 32))
    if card:
        out.append(card)
    out.append(tray(row, page))
    out.append(dock())
    out.append(search_pill())
    out.append(nav_handle(True))
    out.append(overlay)
    return "".join(out)


# ------------------------------------------------------------------ widgets (third-party content, drawn generically)

def w_agenda(office=False):
    if office:
        rows = [("10:30", "Design review", "Room 4 · in 6 min", "var(--wc-1)", True),
                ("13:00", "Lunch with Priya", "Canteen", "var(--wc-2)", False),
                ("16:00", "1:1 with Sam", "Meet", "var(--wc-3)", False)]
        head = "Tuesday 25 · Next in 6 min"
    else:
        rows = [("08:45", "School drop-off", "", "var(--wc-2)", False),
                ("10:30", "Design review", "Room 4", "var(--wc-1)", False),
                ("13:00", "Lunch with Priya", "Canteen", "var(--wc-3)", False)]
        head = "Tuesday 25 November"
    items = "".join(f'<div class="ag-row{" now" if now else ""}"><i style="background:{c}"></i><span class="ag-t">{t}</span>'
                    f'<span class="ag-b"><b>{e(n)}</b>{f"<small>{e(s)}</small>" if s else ""}</span></div>'
                    for t, n, s, c, now in rows)
    return (f'<div class="wdg"><div class="wdg-h"><span>{e(head)}</span>{glyph("calendar", 16)}</div>{items}</div>', 176)


def w_playing():
    return ('<div class="wdg wplay"><div class="art">' + glyph("mic", 26, "#fff", 2) + '</div>'
            '<div class="pl-meta"><small>Field Notes · Ep. 214</small><b>The quiet city</b>'
            '<div class="pbar"><i style="width:48%"></i></div><div class="ptime"><span>23:10</span><span>48:02</span></div></div>'
            '<div class="pctl">' + glyph("skip-b", 22) + '<span class="pp">' + glyph("pause", 20) + '</span>' + glyph("skip-f", 22) + '</div></div>', 132)


def w_alarm():
    return ('<div class="wdg walarm"><div><small>Next alarm</small><div class="al-t">06:30</div><small>Wed · in 6 h 43 min</small></div>'
            '<div class="al-r"><span class="tog on"><i></i></span><small>Bedtime 23:30</small></div></div>', 124)


def w_tasks():
    items = [("Draft Q1 plan", False), ("Review Sam's PR", False), ("Book dentist", False), ("Send invoice", True)]
    rows = "".join(f'<div class="tk{" done" if d else ""}"><i></i><span>{e(t)}</span></div>' for t, d in items)
    return (f'<div class="wdg"><div class="wdg-h"><span>Today · 3 left</span>{glyph("check", 16)}</div>{rows}</div>', 176)


def w_weather():
    hrs = "".join(f'<div><small>{h}</small>{glyph(g, 18)}<span>{t}°</span></div>'
                  for h, g, t in [("09", "cloudsun", 17), ("10", "cloudsun", 18), ("11", "cloudsun", 19), ("12", "cloudsun", 20), ("13", "cloudsun", 20)])
    return (f'<div class="wdg wwx"><div class="wx-now"><span class="wx-t">17°</span><span><b>Partly cloudy</b><small>H 21° · L 12°</small></span></div>'
            f'<div class="wx-h">{hrs}</div></div>', 140)


# ------------------------------------------------------------------ cards (72 dp, one at a time)

def card(icon, title, body, tone="", trailing=""):
    return (f'<div class="abs hcard {tone}" style="{st(left=16, top=CARD_Y, width=380, height=CARD_H)}">'
            f'<span class="cic">{glyph(icon, 20)}</span><span class="ctx"><b>{e(title)}</b><small>{body}</small></span>{trailing}</div>')


def card_first_run():
    return card("sparkle", "Suggestions get better this week", "Started from 30 days of usage history. Swipe to dismiss.")


def card_permission():
    return card("alert", "Usage access is off", "No suggestions until it's back. Tap to turn it on.", "danger",
                f'<span class="ctr">{glyph("chev-r", 20)}</span>')


def card_gap():
    return card("alert", "Some activity wasn't recorded", "Tue 02:10–05:40. Suggestions may be less sure today.", "info")


def card_place():
    chips = '<span class="cchips"><span class="cchip">Home</span><span class="cchip">Office</span><span class="cchip ghost">Skip</span></span>'
    return card("pin", "Name this place? 5th visit", chips, "tall")


def card_mode():
    acts = '<span class="cacts"><span class="cbtn pri">Save</span><span class="cbtn">Not now</span></span>'
    return card("clock", "Save this routine as a mode?", "Weekdays 09–11 · Office", "", acts)


def card_score():
    return (f'<div class="abs hcard score" style="{st(left=16, top=CARD_Y, width=380, height=CARD_H)}">'
            f'<span class="sc-n">7<small>/10</small></span><span class="ctx"><b>Your next app was in the row 7 times in 10</b>'
            f'<small>This week · up from 6 in 10 · <u>Corrections (4)</u></small></span></div>')


# ------------------------------------------------------------------ sheets, menus

def sheet(content, height, scrim=True):
    s = '<div class="abs scrim"></div>' if scrim else ""
    return (f'{s}<div class="abs sheet" style="{st(left=0, top=H - height, width=W, height=height)}">'
            f'<div class="handle"></div>{content}</div>{nav_handle(False)}')


def action_sheet(app, why, never_place="Office", shortcut=None):
    lab = shortcut[0] if shortcut else label(app)
    icon = app_icon(app, 44, badge=shortcut[1] if shortcut else None, initial=shortcut[2] if shortcut else None)
    rows = [("eye-off", "Not now", "Hide for 2 hours in this context"),
            ("pin-off", "Never here", f"Never suggest at {never_place}"),
            ("dock", "Pin to dock", "Dock is full: pick one to replace"),
            ("app-info", "App info", "")]
    acts = "".join(f'<div class="srow">{glyph(g, 20)}<span><b>{e(t)}</b>{f"<small>{e(s)}</small>" if s else ""}</span></div>'
                   for g, t, s in rows)
    c = (f'<div class="sh-head">{icon}<span><b class="t-title3">{e(lab)}</b><small>Suggested · slot 1 of 4</small></span></div>'
         f'<div class="why"><span class="t-overline">Why this?</span><p class="t-callout">{e(why)}</p></div>'
         f'<div class="sdiv"></div>{acts}')
    return sheet(c, 438)


def context_sheet():
    rows = [("pin", "Place", "Office", "Wi-Fi · 214 visits"), ("clock", "Hour block", "Tue 10:00–11:00", "Hour 34 of 168"),
            ("walk", "Motion", "Still", "Since 09:12"), ("building", "Mode", "Office", "Confirmed 12 Nov")]
    r = "".join(f'<div class="kv">{glyph(g, 20)}<span class="kk">{k}</span><span class="v"><b>{e(v)}</b><small>{e(s)}</small></span></div>'
                for g, k, v, s in rows)
    rungs = "".join(f'<span class="rchip{" on" if on else ""}">{n}</span>'
                    for n, on in [("L0", True), ("L1", True), ("L2", True), ("L3", False), ("L4", False)])
    c = (f'<div class="sh-title"><b class="t-title2">Why this layout</b><small>Read when the screen turned on at 10:24</small></div>{r}'
         f'<div class="kv">{glyph("bars", 20)}<span class="kk">Rungs on</span><span class="v rchips">{rungs}</span></div>'
         f'<div class="sdiv"></div>'
         f'<div class="srow link">{glyph("gear", 20)}<span><b>Settings</b></span>{glyph("chev-r", 18)}</div>'
         f'<div class="srow link">{glyph("bars", 20)}<span><b>Scorecard</b></span>{glyph("chev-r", 18)}</div>')
    return sheet(c, 540)


def widget_menu(top):
    items = [("pushpin", "Pin for 1 hour"), ("info", "Why this?"), ("plus", "Add widget"), ("trash", "Remove")]
    r = "".join(f'<div class="mi">{glyph(g, 20)}<span>{t}</span></div>' for g, t in items)
    return (f'<div class="abs dim"></div><div class="abs menu" style="{st(left=148, top=top, width=232)}">'
            f'<div class="mh">Agenda · Calendar</div>{r}</div>')


# ------------------------------------------------------------------ markers (annotation layer)

def tap(x, y, text, dx=30, dy=-14, long=False, haptic=None):
    ring = '<i class="r2"></i>' if long else ""
    h = f'<em>{e(haptic)}</em>' if haptic else ""
    return (f'<div class="mk" style="{st(left=x - 22, top=y - 22)}"><i class="r1"></i>{ring}</div>'
            f'<div class="mkl" style="{st(left=x + dx, top=y + dy)}">{e(text)}{h}</div>')


def swipe(x1, y1, x2, y2, text, lx=None, ly=None):
    lx = x2 + 12 if lx is None else lx
    ly = y2 - 14 if ly is None else ly
    return (f'<svg class="mks" width="{W}" height="{H}" viewBox="0 0 {W} {H}" aria-hidden="true">'
            f'<defs><marker id="ah{x1}{y1}" markerWidth="8" markerHeight="8" refX="4" refY="4" orient="auto">'
            f'<path d="M0 0 8 4 0 8z" fill="var(--ann)"/></marker></defs>'
            f'<circle cx="{x1}" cy="{y1}" r="10" fill="var(--ann)" fill-opacity=".35" stroke="var(--ann)" stroke-width="2"/>'
            f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="var(--ann)" stroke-width="3" stroke-linecap="round" marker-end="url(#ah{x1}{y1})"/></svg>'
            f'<div class="mkl" style="{st(left=lx, top=ly)}">{e(text)}</div>')


def event(text, y=44):
    return f'<div class="mke" style="{st(top=y)}">{glyph("bolt", 14)}{e(text)}</div>'


# ------------------------------------------------------------------ canvas screens

def canvas(time, body, nav=True):
    return f'{status_bar(time, False)}{body}{nav_handle(False) if nav else ""}'


def keyboard(highlight=None):
    rows = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
    def key(ch):
        hl = " hl" if highlight and ch == highlight else ""
        return f'<span class="k{hl}">{ch}</span>'
    r1 = "".join(key(c) for c in rows[0])
    r2 = "".join(key(c) for c in rows[1])
    r3 = '<span class="k fn">⇧</span>' + "".join(key(c) for c in rows[2]) + '<span class="k fn">⌫</span>'
    r4 = '<span class="k fn w2">?123</span><span class="k fn">,</span><span class="k sp"></span><span class="k fn">.</span><span class="k fn ent w2">↵</span>'
    return (f'<div class="abs kb" style="{st(left=0, top=KB_TOP, width=W, height=H - KB_TOP)}">'
            f'<div class="kstrip"><span>{glyph("keyboard", 18)}</span></div>'
            f'<div class="kr">{r1}</div><div class="kr in">{r2}</div><div class="kr">{r3}</div><div class="kr">{r4}</div></div>')


def search_field(q, caret=True):
    txt = (f'<span class="q">{e(q)}</span>' if q else '<span class="ph">Search apps and shortcuts</span>')
    clr = f'<span class="clr">{glyph("x", 18)}</span>' if q else ""
    return (f'<div class="abs sfield" style="{st(left=16, top=FIELD_Y, width=380, height=48)}">'
            f'{glyph("search", 20)}{txt}{"<i class=caret></i>" if caret else ""}{clr}</div>')


def hl(text, idxs):
    return "".join(f"<b>{e(c)}</b>" if i in idxs else e(c) for i, c in enumerate(text))


def result_row(key, text_html, sub, top=False, badge=None, initial=None):
    enter = '<span class="ent-hint">↵ Enter</span>' if top else ""
    return (f'<div class="rrow{" top" if top else ""}">{app_icon(key, 40, badge=badge, initial=initial)}'
            f'<span class="rtx"><span class="rl">{text_html}</span><small>{e(sub)}</small></span>{enter}</div>')


def search_screen(q, results_html, highlight=None, time="10:26"):
    body = (f'<div class="abs sres" style="{st(left=0, top=32, width=W, height=FIELD_Y - 32 - 8)}">{results_html}</div>'
            f'{search_field(q)}{keyboard(highlight)}')
    return canvas(time, body, nav=False) + nav_handle(False)


TOP8 = [{"key": "teamchat"}, {"key": "mail"}, {"key": "docs"}, {"key": "chat", "initial": "P", "color": "#0E7490", "badge": "chat", "label": "Priya"},
        {"key": "calendar"}, {"key": "meet"}, {"key": "notes"}, {"key": "tasks"}]


def zero_query():
    cells = "".join(f'<div class="gcell">{app_icon(s["key"], 48, badge=s.get("badge"), initial=s.get("initial"), color=s.get("color"))}'
                    f'<span>{e(s.get("label") or label(s["key"]))}</span></div>' for s in TOP8)
    az = []
    for letter, keys in [("A", ["audiobooks"]), ("B", ["bank", "browser"]), ("C", ["calculator", "calendar", "camera", "chat", "clips"])]:
        az.append(f'<div class="azh">{letter}</div>')
        az += [f'<div class="azr">{app_icon(k, 36)}<span>{e(label(k))}</span></div>' for k in keys]
    return (f'<div class="t-overline sec">Suggested</div><div class="grid8">{cells}</div>'
            f'<div class="t-overline sec">All apps · A–Z</div><div class="az">{"".join(az)}</div><div class="fadeb"></div>')


def results_t():
    rows = [("teamchat", hl("Team Chat", {0}), "App", True), ("tasks", hl("Tasks", {0}), "App", False),
            ("translate", hl("Translate", {0}), "App", False), ("transit", hl("Transit", {0}), "App", False),
            ("train", hl("Train Times", {0}), "App", False), ("sleep", hl("Sleep Timer", {6}), "App · word-start match", False)]
    return '<div class="rlist">' + "".join(result_row(k, t, s, top) for k, t, s, top in rows) + '</div>'


def results_fuzzy():
    return ('<div class="rlist">' + result_row("podcasts", hl("Podcasts", {0, 2, 3, 6, 7}), "App · fuzzy match", True)
            + '<div class="rnote">No closer matches. Letters only need to appear in order.</div></div>')


def results_shortcut():
    return ('<div class="rlist">'
            + result_row("chat", 'Message <b>Amma</b>', "Shortcut · Chat", True, badge="chat", initial="A")
            + result_row("phone", 'Call <b>Amma</b>', "Shortcut · Phone", False, badge="phone", initial="A")
            + result_row("contacts", '<b>Amma</b> · Contact card', "Shortcut · Contacts", False, badge="contacts", initial="A")
            + '</div>')


# ------------------------------------------------------------------ app-open frames (for flows)

def app_open(key, title, time="10:25"):
    lab, col, g, _ = APPS[key]
    lines = "".join(f'<div class="skl" style="width:{w}%"></div>' for w in (92, 70, 84, 60, 88, 52, 76))
    return canvas(time, f'<div class="abs appbar" style="{st(left=0, top=32, width=W, height=64)};background:{col}">'
                        f'{glyph(g, 22, "#fff")}<span>{e(lab)}</span></div>'
                        f'<div class="abs appbody" style="{st(left=16, top=112, width=380)}"><b class="t-title3">{e(title)}</b>{lines}</div>')


# ------------------------------------------------------------------ onboarding

def ob(step, title, sentence, illo, primary, secondary=None, tag="Required", extra="", disabled=False, time="09:02"):
    seg = "".join(f'<i class="{"on" if i < step else ""}"></i>' for i in range(6))
    tg = f'<span class="tag{" opt" if tag == "Optional" else ""}">{tag}</span>' if tag else ""
    sec = f'<div class="abs btn ghost" style="{st(left=16, top=759, width=380, height=48)}">{e(secondary)}</div>' if secondary else ""
    body = (f'<div class="abs obp" style="{st(left=16, top=48, width=380)}"><div class="segs">{seg}</div>'
            f'<span class="t-caption">Step {step} of 6</span>{tg}</div>'
            f'<div class="abs illo" style="{st(left=16, top=104, width=380, height=256)}">{illo}</div>'
            f'<div class="abs obt" style="{st(left=16, top=384, width=380)}"><h1 class="t-title1">{e(title)}</h1>'
            f'<p class="t-body">{e(sentence)}</p>{extra}</div>'
            f'{sec}<div class="abs btn pri{" dis" if disabled else ""}" style="{st(left=16, top=819, width=380, height=48)}">{e(primary)}</div>')
    return canvas(time, body)


def illo_welcome():
    row = "".join(f'<div>{app_icon(k, 44)}<small>{label(k)}</small></div>' for k in ["mail", "news", "fit", "transit"])
    return (f'<div class="il-home"><div class="il-ctx">{glyph("clock", 14)} 08:12 · Home · Still</div>'
            f'<div class="il-row">{row}</div><div class="il-lock">{glyph("lock", 14)} Learned on this phone. No internet permission.</div></div>')


def illo_usage():
    ev = [("08:02", "mail"), ("08:05", "news"), ("08:11", "transit"), ("08:40", "music")]
    r = "".join(f'<div class="il-ev"><span>{t}</span>{app_icon(k, 28)}<b>{label(k)}</b><small>opened</small></div>' for t, k in ev)
    return f'<div class="il-list">{r}<div class="il-cap">Which app, and when. Never what you do inside it.</div></div>'


def illo_activity():
    m = "".join(f'<span class="il-m{" on" if on else ""}">{glyph(g, 16)}{t}</span>' for g, t, on in
                [("walk", "Walking", False), ("home", "Still", False), ("car", "In vehicle", True)])
    return (f'<div class="il-list"><div class="il-sub">Motion</div><div class="il-ms">{m}</div>'
            f'<div class="il-sub">Place</div><div class="il-place">{glyph("wifi", 18)}<span><b>Office</b><small>Wi-Fi network you see on weekdays</small></span></div>'
            f'<div class="il-cap">Read when the home screen appears. Never in the background.</div></div>')


def illo_notif():
    return (f'<div class="il-list"><div class="il-notif">{app_icon("chat", 32)}<span><b>Priya</b><small>New message</small></span><em>now</em></div>'
            f'<div class="il-arrow">{glyph("chev-d", 20)}</div>'
            f'<div class="il-row sm">' + "".join(f'<div>{app_icon(k, 40)}<small>{label(k)}</small></div>' for k in ["chat", "mail", "docs", "teamchat"])
            + '</div><div class="il-cap">Sender names are hashed. Message text is never read.</div></div>')


def illo_default():
    return (f'<div class="il-def"><span class="il-hb"></span><span>{glyph("arrow-r", 22)}</span>'
            f'<span class="il-aug">{glyph("augur", 40)}</span></div><div class="il-cap c">Press Home or swipe up from the bottom edge and you land on Augur.</div>')


def setup_home():
    dock_ = "".join(f'<div class="su-d">{app_icon(k, 48)}<small>{label(k)}</small><span class="su-x">{glyph("x", 12)}</span></div>' for k in DOCK)
    tags = [("feed", True), ("clips", True), ("forum", True), ("puzzle", False), ("video", False)]
    tg = "".join(f'<div class="su-t">{app_icon(k, 32)}<span>{label(k)}</span><span class="tog{" on" if on else ""}"><i></i></span></div>' for k, on in tags)
    seg = "".join(f'<i class="on"></i>' for _ in range(4)) + '<i class="on"></i><i></i>'
    body = (f'<div class="abs obp" style="{st(left=16, top=48, width=380)}"><div class="segs">{seg}</div>'
            f'<span class="t-caption">Step 5 of 6</span></div>'
            f'<div class="abs obt" style="{st(left=16, top=96, width=380)}"><h1 class="t-title1">Set up your home</h1>'
            f'<p class="t-body">Pick your dock, then tag apps that pull you in.</p></div>'
            f'<div class="abs su" style="{st(left=16, top=200, width=380)}">'
            f'<div class="t-overline">Dock · from your most used</div><div class="su-dock">{dock_}</div>'
            f'<div class="t-overline">Distracting apps · hidden during focus hours</div><div class="su-tags">{tg}</div>'
            f'<div class="t-overline">Focus hours</div><div class="su-fh">{glyph("focus", 20)}<span><b>Weekdays</b><small>09:00–13:00</small></span>{glyph("chev-r", 18)}</div></div>'
            f'<div class="abs btn pri" style="{st(left=16, top=819, width=380, height=48)}">Continue</div>')
    return canvas("09:05", body)


def ob_denied():
    st_rows = (f'<div class="perm ok">{glyph("walk", 20)}<span><b>Physical activity</b><small>Allowed</small></span>{glyph("check", 18)}</div>'
               f'<div class="perm bad">{glyph("pin-off", 20)}<span><b>Location</b><small>Denied. Augur can’t tell your places apart.</small></span>{glyph("alert", 18)}</div>')
    return ob(3, "Location is still off", "Turn on precise location while using the app. Augur reads it only while the home screen is visible.",
              f'<div class="il-list">{st_rows}<div class="il-cap">Android won’t ask again from here, so use App settings.</div></div>',
              "Open app settings", None, "Required",
              '<div class="blocked">' + glyph("lock", 14) + ' Continue unlocks once location is allowed.</div>')


# ------------------------------------------------------------------ system frames (flows only)

def sys_dialog(title, body, buttons, under, icon="walk"):
    b = "".join(f'<div class="sdb{" pri" if i == 0 else ""}">{e(t)}</div>' for i, t in enumerate(buttons))
    return (under + '<div class="abs scrim"></div>'
            f'<div class="abs sysd" style="{st(left=24, top=300, width=364)}"><span class="systag">System</span>{glyph(icon, 24)}'
            f'<b>{e(title)}</b>{f"<p>{body}</p>" if body else ""}<div class="sdbs">{b}</div></div>')


def sys_location(under):
    return (under + '<div class="abs scrim"></div>'
            f'<div class="abs sysd" style="{st(left=24, top=230, width=364)}"><span class="systag">System</span>{glyph("pin", 24)}'
            '<b>Allow Augur to access this device’s location?</b>'
            '<div class="locopt"><span class="lo on"><i></i>Precise</span><span class="lo"><i></i>Approximate</span></div>'
            '<div class="sdbs col"><div class="sdb pri">While using the app</div><div class="sdb">Only this time</div><div class="sdb">Don’t allow</div></div></div>')


def sys_toggle_screen(title, row, time="09:03"):
    return canvas(time, f'<div class="abs sysbar" style="{st(left=0, top=32, width=W, height=64)}">{glyph("chev-l", 22)}<span>{e(title)}</span><span class="systag">System</span></div>'
                        f'<div class="abs syslist" style="{st(left=0, top=112, width=W)}">'
                        f'<div class="sysrow">{app_icon("calculator", 36)}<span><b>Calculator</b><small>Not allowed</small></span></div>'
                        f'<div class="sysrow hi"><span class="aug36">{glyph("augur", 22)}</span><span><b>Augur</b><small>{e(row)}</small></span><span class="tog on"><i></i></span></div>'
                        f'<div class="sysrow">{app_icon("fit", 36)}<span><b>Fit</b><small>Not allowed</small></span></div></div>')


def sys_role(under):
    return (under + '<div class="abs scrim"></div>'
            f'<div class="abs sysd" style="{st(left=24, top=280, width=364)}"><span class="systag">System</span>{glyph("home", 24)}'
            '<b>Set Augur as your default home app?</b>'
            f'<div class="rolel"><span class="ro on"><i></i><span class="aug24">{glyph("augur", 16)}</span>Augur</span>'
            '<span class="ro"><i></i><span class="aug24 sys"></span>System launcher</span></div>'
            '<div class="sdbs"><div class="sdb">Cancel</div><div class="sdb pri">Set as default</div></div></div>')


# ------------------------------------------------------------------ settings

def settings_frame(title, body, time="21:14"):
    return canvas(time, f'<div class="abs sbar" style="{st(left=4, top=36, width=48, height=48)}">{glyph("chev-l", 24)}</div>'
                        f'<div class="abs sttl" style="{st(left=16, top=92, width=380)}"><h1 class="t-title1">{e(title)}</h1></div>'
                        f'<div class="abs sbody" style="{st(left=16, top=144, width=380)}">{body}</div>')


def seg3(active):
    return '<span class="seg">' + "".join(f'<i class="{"on" if o == active else ""}">{o}</i>' for o in ("Auto", "On", "Off")) + '</span>'


def st_intelligence():
    rungs = [
        ("L0", "Frequency and recency", True, "Baseline. Always on.", "Top-4 52.4%"),
        ("L1", "App sequences", True, "On: +3.4 points over L0 on 486 held-out launches.", "Top-4 55.8%  +3.4"),
        ("L2", "Time, place and motion", True, "On: +6.1 points over L0+L1.", "Top-4 61.9%  +6.1"),
        ("L3", "Exploration slot", False, "Off: +0.6 points. Needs +2.0.", "Top-4 62.5%  +0.6"),
        ("L4", "Learned ranker", False, "Off: needs 300 held-out launches, has 212.", "Not run"),
    ]
    rows = "".join(f'<div class="rung"><div class="rg-h"><span class="rg-id">{i}</span><b>{e(n)}</b>'
                   f'<span class="pill{" on" if on else ""}"><i></i>{"On" if on else "Off"}</span></div>'
                   f'<small>{e(why)}</small><div class="rg-f"><span class="t-mono">{e(num)}</span>{seg3("Auto")}</div></div>'
                   for i, n, on, why, num in rungs)
    head = '<div class="sinfo">Last replay Sun 23 Nov, 03:10 · held-out week 17–23 Nov</div>'
    adv = f'<div class="adv"><span><b>Advanced</b><small>τ 0.05 · stickiness 1.15× · half-life 7 d</small></span>{glyph("chev-d", 20)}</div>'
    return settings_frame("Intelligence", head + rows + adv)


def st_experiment():
    weeks = [("1", "A", "17 Nov", "3.9 s", "31%", "52%", "done"), ("2", "B", "24 Nov", "3.1 s", "22%", "63%", "now"),
             ("3", "A", "1 Dec", "–", "–", "–", ""), ("4", "B", "8 Dec", "–", "–", "–", "")]
    tr = "".join(f'<div class="wk {s}"><span>W{w}</span><span class="arm {a.lower()}">{a}</span><span>{d}</span>'
                 f'<span class="t-mono">{u}</span><span class="t-mono">{sh}</span><span class="t-mono">{t4}</span></div>'
                 for w, a, d, u, sh, t4, s in weeks)
    body = (f'<div class="xcard"><span class="pill on info"><i></i>Running</span><b class="t-title3">Week 2 of 4 · Arm B</b>'
            f'<small>A = L0 with sticky slots. B = rungs on now (L0, L1, L2). Arms switch Mondays at 00:00.</small></div>'
            f'<div class="t-overline sec2">Results so far</div>'
            f'<div class="wk hd"><span>Week</span><span>Arm</span><span>From</span><span>Unlock→app</span><span>Search</span><span>Top-4</span></div>{tr}'
            f'<div class="sinfo pad">Week 2 so far (3 of 7 days). Passes if B beats A in every B week on median unlock-to-app time and search share.</div>'
            f'<div class="xrow">{glyph("x", 20)}<span><b>Stop experiment</b><small>Results so far are kept</small></span></div>')
    return settings_frame("Experiment", body)


def st_data():
    body = (f'<div class="sinfo">augur.db · 38 MB · 214,331 events since 3 Nov · encrypted on this phone</div>'
            f'<div class="grp"><div class="gr">{glyph("share", 20)}<span><b>Export database</b><small>Sends a decrypted copy through the share sheet. Anyone with the file can read your history.</small></span>{glyph("chev-r", 18)}</div>'
            f'<div class="gr">{glyph("clock", 20)}<span><b>Event-log retention</b><small>Keep forever</small></span>{glyph("chev-r", 18)}</div></div>'
            f'<div class="grp"><div class="gr danger">{glyph("trash", 20)}<span><b>Erase all learning</b><small>Deletes everything Augur has learned. This can’t be undone.</small></span></div></div>')
    return settings_frame("Data", body)


def st_focus():
    days = [("Mon", "09:00–13:00"), ("Tue", "09:00–13:00"), ("Wed", "09:00–13:00"), ("Thu", "09:00–13:00"), ("Fri", "09:00–13:00"), ("Sat", "Off"), ("Sun", "Off")]
    d = "".join(f'<div class="fd"><span>{a}</span><span class="t-mono{" off" if b == "Off" else ""}">{b}</span>{glyph("chev-r", 16)}</div>' for a, b in days)
    tags = [("feed", True), ("clips", True), ("forum", True), ("puzzle", False), ("video", False)]
    t = "".join(f'<div class="su-t">{app_icon(k, 32)}<span>{label(k)}</span><span class="tog{" on" if on else ""}"><i></i></span></div>' for k, on in tags)
    body = (f'<div class="sinfo">Tagged apps are never suggested during focus hours and need a search to open.</div>'
            f'<div class="t-overline sec2">Focus hours</div><div class="grp fdays">{d}</div>'
            f'<div class="t-overline sec2">Tagged apps</div><div class="grp tags">{t}</div>')
    return settings_frame("Focus", body)


# ------------------------------------------------------------------ widget picker

def widget_picker():
    groups = [("calendar", [("Agenda", "4 × 2", w_agenda()[0]), ("Month", "4 × 3", None)]),
              ("podcasts", [("Now playing", "4 × 2", w_playing()[0])]),
              ("weather", [("Today", "4 × 2", None)])]
    out = []
    for k, ws in groups:
        out.append(f'<div class="wpg">{app_icon(k, 28)}<b>{label(k)}</b><small>{len(ws)} widget{"s" if len(ws) > 1 else ""}</small></div>')
        for n, size, prev in ws:
            pv = f'<div class="wpv">{prev}</div>' if prev else f'<div class="wpv blank">{glyph("calendar" if k == "calendar" else "cloudsun", 28)}</div>'
            out.append(f'<div class="wpi">{pv}<div class="wpm"><span><b>{n}</b><small>{size}</small></span><span class="cbtn pri">Add</span></div></div>')
    c = (f'<div class="sh-title"><b class="t-title2">Add a widget</b><small>It joins the stack. Augur shows the one you’re likely to need.</small></div>'
         f'<div class="wpl">{"".join(out)}</div>')
    return sheet(c, 820)
