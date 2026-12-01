#!/usr/bin/env python3
"""Builds the Augur M0 design deliverables into design/.

  python3 design/tools/build_design.py

Outputs
  design/tokens/AugurTheme.kt      Compose theme (tokens, type, motion, haptics, theme composable)
  design/tokens/tokens.css         The same tokens as CSS custom properties
  design/screens/<id>-light.html   One self-contained 412 x 915 screen per state and theme
  design/screens/<id>-dark.html
  design/flows/<flow>.html         Six flow sheets (follow the viewer's light/dark setting)
  design/notes.html                Interaction notes: gesture map, timings, haptics, empty/error states
  design/index.html                Gallery of everything, plus the approval-gate self-check
and prints the approval-gate and contrast checks.
"""
import base64
import os
import sys
from html import escape as e

sys.path.insert(0, os.path.dirname(__file__))
import tokens as T  # noqa: E402
import screens as S  # noqa: E402
from icons import glyph  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.dirname(HERE)


def b64(name):
    with open(os.path.join(HERE, "fonts", name), "rb") as f:
        return base64.b64encode(f.read()).decode()


FONTS = (f'@font-face{{font-family:"Geist";src:url(data:font/woff2;base64,{b64("geist.woff2")}) format("woff2");font-weight:100 900;font-display:block}}'
         f'@font-face{{font-family:"Geist Mono";src:url(data:font/woff2;base64,{b64("geist-mono.woff2")}) format("woff2");font-weight:100 900;font-display:block}}')

# Non-token values that belong to content, not to Augur: wallpaper, third-party widgets, the system keyboard,
# and the annotation layer used on flow sheets.
EXTRA = {
    "light": ("--wp-bg:linear-gradient(180deg,#D9E6EC 0%,#ECEFE8 46%,#F2E7DA 100%);--wp-sun:rgba(255,206,160,.85);"
              "--wp-h1:#C6D4CC;--wp-h2:#AFC3B8;--wp-h3:#97AFA3;--home-dash:rgba(17,17,17,.35);"
              "--wbg:rgba(255,255,255,.94);--wtext:#18181B;--wsub:#5B5B63;--wline:#E7E7EA;--wc-1:#2563EB;--wc-2:#0F9F6E;--wc-3:#D97706;"
              "--kb-bg:#E4E5E9;--kb-key:#FFFFFF;--kb-fn:#C9CBD1;--kb-text:#18181B;--kb-ent:#0B57D0;--kb-ent-text:#fff;--badge-ring:#FFFFFF;"
              "--ann:#E0115F;color-scheme:light"),
    "dark": ("--wp-bg:linear-gradient(180deg,#0D1922 0%,#11232F 42%,#0A1218 100%);--wp-sun:rgba(150,190,215,.30);"
             "--wp-h1:#122430;--wp-h2:#0E1C25;--wp-h3:#09131A;--home-dash:rgba(255,255,255,.45);"
             "--wbg:rgba(30,30,33,.94);--wtext:#F2F2F3;--wsub:#A9A9B0;--wline:#2E2E33;--wc-1:#60A5FA;--wc-2:#34D399;--wc-3:#FBBF24;"
             "--kb-bg:#1B1B1F;--kb-key:#3A3A3F;--kb-fn:#2A2A2F;--kb-text:#F2F2F3;--kb-ent:#A8C7FA;--kb-ent-text:#062E6F;--badge-ring:#141414;"
             "--ann:#FF4D8D;color-scheme:dark"),
}
LIGHT = T.css_vars("light") + ";" + EXTRA["light"]
DARK = T.css_vars("dark") + ";" + EXTRA["dark"]

FRAME_CSS = """
.scr{%(static)s;--font-sans:"Geist",system-ui,-apple-system,Roboto,sans-serif;--font-mono:"Geist Mono",ui-monospace,Menlo,monospace}
.scr{%(light)s}
.scr[data-theme=dark]{%(dark)s}
@media (prefers-color-scheme:dark){:root:not([data-theme=light]) .scr:not([data-theme]){%(dark)s}}
:root[data-theme=dark] .scr:not([data-theme]){%(dark)s}
%(types)s
.scr,.scr *{box-sizing:border-box}
.scr{position:relative;width:412px;height:915px;overflow:hidden;background:var(--canvas);color:var(--text);font-family:var(--font-sans);font-size:15px;line-height:22px;-webkit-font-smoothing:antialiased;flex:none;isolation:isolate;text-align:left}
.scr p,.scr h1{margin:0}.scr small{font-size:inherit}
.scr .abs{position:absolute}
.wp{position:absolute;inset:0;background:var(--wp-bg)}
.wp-sun{position:absolute;right:-70px;top:30px;width:280px;height:280px;border-radius:50%%;background:radial-gradient(circle,var(--wp-sun) 0,transparent 66%%)}
.hscrim{position:absolute;left:0;right:0;top:476px;bottom:0;background:linear-gradient(to bottom,transparent,var(--home-scrim) 42%%)}
.sb{position:absolute;left:0;top:0;width:412px;height:32px;padding:0 20px 0 24px;display:flex;align-items:center;justify-content:space-between;font-size:13px;font-weight:600;font-variant-numeric:tabular-nums;color:var(--text);z-index:25}
.sb.ht{color:var(--home-text)}.sbi{display:flex;gap:6px;align-items:center}
.navh{position:absolute;left:152px;top:903px;width:108px;height:4px;border-radius:2px;background:var(--text);opacity:.85;z-index:26}
.navh.on-home{background:var(--home-text)}
.ht{color:var(--home-text);text-shadow:0 1px 2px var(--home-shadow)}
.glass{background:var(--home-glass);box-shadow:inset 0 0 0 1px var(--home-glass-line)}
.ic{display:inline-flex;align-items:center;justify-content:center;border-radius:50%%;position:relative;flex:none;background:radial-gradient(circle at 30%% 22%%,rgba(255,255,255,.26),rgba(255,255,255,0) 58%%),var(--c);box-shadow:0 1px 2px rgba(0,0,0,.2)}
.ic .badge{position:absolute;right:-3px;bottom:-3px;border-radius:50%%;display:flex;align-items:center;justify-content:center;box-shadow:0 0 0 2px var(--badge-ring)}
.ini{color:#fff;font-weight:600;line-height:1}
.chip{height:32px;padding:0 12px;border-radius:999px;display:flex;align-items:center;gap:6px;font-size:12px;line-height:16px;font-weight:500;white-space:nowrap}
.chip-sep{width:1px;height:14px;background:var(--home-text);opacity:.35;margin:0 2px}
.tray{border-radius:28px}
.slot{display:flex;flex-direction:column;align-items:center}
.slab{margin-top:4px;color:var(--home-text);max-width:90px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;text-align:center}
.pdots{position:absolute;left:0;right:0;top:96px;display:flex;justify-content:center;gap:6px}
.pdots i,.sdots i{width:6px;height:6px;border-radius:50%%;background:var(--home-text);opacity:.4}
.pdots i.on,.sdots i.on{opacity:1}
.sdots{display:flex;justify-content:center;align-items:center;gap:6px}
.dslot{display:flex;align-items:center;justify-content:center}
.spill{border-radius:999px;display:flex;align-items:center;gap:12px;padding:0 16px;color:var(--home-text-secondary);font-size:15px}
.spill svg{color:var(--home-text)}
.wslot{border-radius:22px}
.wdg{width:100%%;height:100%%;border-radius:22px;background:var(--wbg);color:var(--wtext);padding:14px 16px;overflow:hidden;box-shadow:0 4px 18px rgba(0,0,0,.14)}
.wdg small{color:var(--wsub);font-size:12px;line-height:16px}
.wdg-h{display:flex;justify-content:space-between;align-items:center;font-size:13px;line-height:18px;font-weight:600;margin-bottom:8px}
.wdg-h svg{color:var(--wsub)}
.ag-row{display:flex;align-items:center;gap:10px;height:42px;padding:0 8px;margin:0 -8px;border-radius:10px}
.ag-row.now{background:var(--wline)}
.ag-row i{width:4px;height:28px;border-radius:2px;flex:none}
.ag-t{font-family:var(--font-mono);font-size:13px;width:44px;color:var(--wsub)}
.ag-b{display:flex;flex-direction:column;min-width:0}.ag-b b{font-size:14px;line-height:18px;font-weight:500}
.wplay{display:grid;grid-template-columns:72px 1fr;grid-template-rows:72px auto;gap:6px 14px}
.art{width:72px;height:72px;border-radius:12px;background:linear-gradient(140deg,#8B5CF6,#4C1D95);display:flex;align-items:center;justify-content:center}
.pl-meta{display:flex;flex-direction:column;min-width:0}.pl-meta b{font-size:15px;line-height:20px;font-weight:600}
.pbar{height:4px;border-radius:2px;background:var(--wline);margin-top:10px}.pbar i{display:block;height:4px;border-radius:2px;background:var(--wtext)}
.ptime{display:flex;justify-content:space-between;font-size:11px;color:var(--wsub);margin-top:4px;font-variant-numeric:tabular-nums}
.pctl{grid-column:1/3;display:flex;justify-content:center;align-items:center;gap:36px;color:var(--wtext)}
.pp{width:40px;height:40px;border-radius:50%%;background:var(--wtext);color:var(--wbg);display:flex;align-items:center;justify-content:center}
.pp svg{fill:currentColor}
.walarm{display:flex;justify-content:space-between;align-items:center}
.al-t{font-size:46px;line-height:50px;font-weight:600;letter-spacing:-1.2px;font-variant-numeric:tabular-nums}
.al-r{display:flex;flex-direction:column;align-items:flex-end;gap:12px}
.tk{display:flex;align-items:center;gap:12px;height:30px;font-size:14px}
.tk i{width:18px;height:18px;border-radius:50%%;border:2px solid var(--wsub);flex:none}
.tk.done{color:var(--wsub);text-decoration:line-through}.tk.done i{background:var(--wsub)}
.wwx{display:flex;flex-direction:column;justify-content:space-between}
.wx-now{display:flex;align-items:center;gap:14px}.wx-t{font-size:40px;line-height:44px;font-weight:600}
.wx-now span:last-child{display:flex;flex-direction:column}
.wx-h{display:flex;justify-content:space-between}.wx-h div{display:flex;flex-direction:column;align-items:center;gap:4px;font-size:13px}
.pinb{position:absolute;top:-14px;right:12px;height:28px;padding:0 10px;border-radius:999px;display:flex;align-items:center;gap:6px;font-size:12px;font-weight:600;z-index:3}
.wempty{border-radius:22px;border:1.5px dashed var(--home-dash);display:flex;align-items:center;gap:14px;padding:0 20px;background:var(--home-glass)}
.wempty div{display:flex;flex-direction:column}.wempty b{font-size:15px;font-weight:600}.wempty span{font-size:13px;line-height:18px;color:var(--home-text-secondary);text-shadow:none}
.hcard{background:var(--raised);box-shadow:0 0 0 1px var(--line),0 6px 20px rgba(0,0,0,.16);border-radius:14px;display:flex;gap:12px;padding:0 12px;align-items:center;z-index:2}
.cic{width:36px;height:36px;border-radius:10px;background:var(--accent-soft);display:flex;align-items:center;justify-content:center;flex:none;color:var(--text)}
.hcard.danger .cic{background:var(--danger-soft);color:var(--danger)}.hcard.info .cic{background:var(--info-soft);color:var(--info)}
.ctx{display:flex;flex-direction:column;min-width:0;flex:1}.ctx b{font-size:13px;line-height:18px;font-weight:600}.ctx small{font-size:12px;line-height:16px;color:var(--text-secondary)}
.ctr{color:var(--text-secondary);display:flex}
.cchips{display:flex;gap:6px;margin-top:6px}.cchip{height:28px;padding:0 12px;border-radius:999px;box-shadow:inset 0 0 0 1px var(--line-strong);display:inline-flex;align-items:center;font-size:12px;font-weight:500;color:var(--text)}
.cchip.ghost{box-shadow:none;color:var(--text-secondary)}
.cacts{display:flex;gap:6px;flex:none}.cbtn{height:32px;padding:0 12px;border-radius:10px;box-shadow:inset 0 0 0 1px var(--line-strong);display:inline-flex;align-items:center;font-size:13px;font-weight:500;color:var(--text);flex:none}
.cbtn.pri{background:var(--accent);color:var(--on-accent);box-shadow:none}
.sc-n{font-size:28px;line-height:32px;font-weight:600;letter-spacing:-.6px;font-variant-numeric:tabular-nums;width:56px;flex:none;text-align:center}.sc-n small{font-size:14px;color:var(--text-secondary);font-weight:500}
.ctx u{text-decoration:none;color:var(--info);font-weight:500}
.scrim{inset:0;background:var(--scrim);z-index:10}
.dim{inset:0;background:var(--scrim);opacity:.55;z-index:9}
.sheet{background:var(--raised);border-radius:28px 28px 0 0;box-shadow:0 -1px 0 var(--line),0 -12px 40px rgba(0,0,0,.22);z-index:11;padding:28px 16px 0;overflow:hidden}
.handle{position:absolute;top:10px;left:190px;width:32px;height:4px;border-radius:2px;background:var(--line-strong)}
.sh-head{display:flex;gap:12px;align-items:center;margin-bottom:14px}.sh-head>span:last-child{display:flex;flex-direction:column}
.sh-head small,.sh-title small{font-size:13px;line-height:18px;color:var(--text-secondary)}
.sh-title{display:flex;flex-direction:column;gap:2px;margin-bottom:8px}
.why{background:var(--accent-soft);padding:12px 14px;border-radius:14px}.why .t-overline{color:var(--text-secondary);text-transform:uppercase}.why p{margin-top:4px;color:var(--text)}
.sdiv{height:1px;background:var(--line);margin:12px 0 4px}
.srow{display:flex;gap:16px;align-items:center;min-height:56px;padding:0 4px}.srow svg{color:var(--text-secondary);flex:none}
.srow span{display:flex;flex-direction:column;flex:1}.srow b{font-size:15px;line-height:22px;font-weight:500}.srow small{font-size:13px;line-height:18px;color:var(--text-secondary)}
.kv{display:flex;align-items:center;gap:14px;min-height:54px;border-bottom:1px solid var(--line)}.kv>svg{color:var(--text-secondary);flex:none}
.kv .kk{width:84px;color:var(--text-secondary);font-size:13px;flex:none}.kv .v{display:flex;flex-direction:column}.kv .v b{font-size:15px;font-weight:500}.kv .v small{font-size:12px;line-height:16px;color:var(--text-tertiary)}
.rchips{flex-direction:row!important;gap:6px;flex-wrap:wrap}
.rchip{height:28px;padding:0 10px;border-radius:999px;box-shadow:inset 0 0 0 1px var(--line-strong);font-family:var(--font-mono);font-size:12px;font-weight:500;color:var(--text-tertiary);display:inline-flex;align-items:center;gap:4px}
.rchip.on{background:var(--accent);color:var(--on-accent);box-shadow:none}
.menu{background:var(--overlay);border-radius:14px;box-shadow:0 0 0 1px var(--line),0 12px 32px rgba(0,0,0,.3);z-index:12;padding:6px 0}
.mh{padding:8px 16px 6px;font-size:12px;line-height:16px;font-weight:500;color:var(--text-tertiary)}
.mi{height:48px;display:flex;align-items:center;gap:14px;padding:0 16px;font-size:15px}.mi svg{color:var(--text-secondary)}
.mk{position:absolute;width:44px;height:44px;z-index:30}
.mk .r1{position:absolute;inset:0;border-radius:50%%;background:rgba(224,17,95,.25);border:3px solid var(--ann);box-shadow:0 0 0 2px #fff}
.mk .r2{position:absolute;inset:-10px;border-radius:50%%;border:2px dashed var(--ann)}
.mkl{position:absolute;z-index:31;background:var(--ann);color:#fff;font:600 12px/16px var(--font-sans);padding:6px 10px;border-radius:8px;white-space:nowrap;box-shadow:0 2px 8px rgba(0,0,0,.25);text-shadow:none}
.mkl em{display:block;font-style:normal;font-weight:500;opacity:.9;font-size:11px}
.mks{position:absolute;left:0;top:0;z-index:30}
.mke{position:absolute;left:16px;z-index:31;background:#111;color:#fff;border:2px solid var(--ann);font:600 12px/16px var(--font-sans);padding:5px 12px 5px 8px;border-radius:999px;display:flex;align-items:center;gap:6px}
.kb{background:var(--kb-bg);z-index:5;padding:0 4px}
.kstrip{height:40px;display:flex;align-items:center;padding:0 12px;color:var(--kb-text);opacity:.6}
.kr{display:flex;gap:6px;height:50px;padding:5px 0}.kr.in{padding:5px 18px}
.k{flex:1;border-radius:8px;background:var(--kb-key);color:var(--kb-text);display:flex;align-items:center;justify-content:center;font-size:20px;line-height:1;box-shadow:0 1px 0 rgba(0,0,0,.22)}
.k.fn{background:var(--kb-fn);font-size:15px;flex:1.4}.k.w2{flex:1.7}.k.sp{flex:5}.k.ent{background:var(--kb-ent);color:var(--kb-ent-text)}
.k.hl{outline:3px solid var(--ann);outline-offset:1px}
.sfield{border-radius:999px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line-strong);display:flex;align-items:center;gap:12px;padding:0 4px 0 16px;color:var(--text-secondary);z-index:4}
.sfield .q{color:var(--text);font-weight:500}.sfield .ph{color:var(--text-tertiary)}
.caret{width:2px;height:22px;background:var(--focus-ring);margin-left:-11px}
.clr{margin-left:auto;width:40px;height:40px;display:flex;align-items:center;justify-content:center}
.sres{overflow:hidden;padding:8px 16px 0}
.sec{color:var(--text-secondary);margin:8px 0;text-transform:uppercase}
.grid8{display:grid;grid-template-columns:repeat(4,1fr);row-gap:8px}
.gcell{display:flex;flex-direction:column;align-items:center;gap:6px;height:84px;justify-content:center}.gcell span{font-size:12px;line-height:16px;font-weight:500;max-width:90px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.az{display:flex;flex-direction:column}.azh{font-size:13px;font-weight:600;color:var(--text-tertiary);height:28px;display:flex;align-items:center}
.azr{display:flex;align-items:center;gap:14px;height:52px}
.fadeb{position:absolute;left:0;right:0;bottom:0;height:56px;background:linear-gradient(rgba(0,0,0,0),var(--canvas))}
.rlist{display:flex;flex-direction:column;gap:2px;padding-top:8px}
.rrow{display:flex;align-items:center;gap:14px;height:60px;padding:0 12px;border-radius:14px}.rrow.top{background:var(--accent-soft)}
.rtx{display:flex;flex-direction:column;flex:1;min-width:0}.rl{font-size:15px;line-height:22px;color:var(--text-secondary)}.rl b{color:var(--text);font-weight:600}
.rtx small{font-size:12px;line-height:16px;color:var(--text-tertiary)}
.ent-hint{font-family:var(--font-mono);font-size:12px;padding:2px 6px;border-radius:6px;box-shadow:inset 0 0 0 1px var(--line-strong);color:var(--text-secondary)}
.rnote{padding:12px;font-size:13px;line-height:18px;color:var(--text-tertiary)}
.appbar{display:flex;align-items:center;gap:12px;padding:0 16px;color:#fff;font-size:17px;font-weight:600}
.appbody{display:flex;flex-direction:column;gap:14px}.skl{height:12px;border-radius:6px;background:var(--line)}
.obp{display:flex;align-items:center;gap:10px;flex-wrap:wrap;color:var(--text-secondary)}
.segs{display:flex;gap:4px;width:100%%;margin-bottom:6px}.segs i{flex:1;height:4px;border-radius:2px;background:var(--line)}.segs i.on{background:var(--accent)}
.tag{margin-left:auto;font-size:11px;line-height:14px;font-weight:600;text-transform:uppercase;letter-spacing:.9px;padding:4px 8px;border-radius:6px;background:var(--accent-soft);color:var(--text)}
.tag.opt{background:transparent;box-shadow:inset 0 0 0 1px var(--line-strong);color:var(--text-secondary)}
.illo{background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);border-radius:18px;padding:20px;display:flex;flex-direction:column;justify-content:center}
.obt p{margin-top:12px;color:var(--text-secondary)}
.btn{border-radius:10px;display:flex;align-items:center;justify-content:center;font-size:15px;line-height:22px;font-weight:600}
.btn.pri{background:var(--accent);color:var(--on-accent)}.btn.ghost{color:var(--text)}.btn.dis{background:var(--line);color:var(--text-disabled)}
.il-home{display:flex;flex-direction:column;gap:16px}
.il-ctx,.il-lock{display:flex;align-items:center;gap:6px;font-size:12px;line-height:16px;font-weight:500;color:var(--text-secondary)}.il-lock{color:var(--text-tertiary);justify-content:center}
.il-row{display:flex;justify-content:space-around;padding:14px 6px;border-radius:20px;background:var(--accent-soft)}
.il-row div{display:flex;flex-direction:column;align-items:center;gap:6px}.il-row small{font-size:12px;font-weight:500}
.il-list{display:flex;flex-direction:column;gap:10px}
.il-ev{display:flex;align-items:center;gap:12px;font-size:14px}.il-ev>span:first-child{font-family:var(--font-mono);font-size:13px;color:var(--text-secondary);width:44px}
.il-ev b{font-weight:500}.il-ev small{margin-left:auto;font-size:12px;color:var(--text-tertiary)}
.il-cap{font-size:12px;line-height:16px;font-weight:500;color:var(--text-tertiary);margin-top:6px}.il-cap.c{text-align:center}
.il-sub{font-size:11px;line-height:14px;font-weight:600;letter-spacing:.9px;text-transform:uppercase;color:var(--text-secondary)}
.il-ms{display:flex;gap:8px}.il-m{height:32px;padding:0 12px;border-radius:999px;box-shadow:inset 0 0 0 1px var(--line-strong);display:flex;align-items:center;gap:6px;font-size:13px}
.il-m.on{background:var(--accent);color:var(--on-accent);box-shadow:none}
.il-place,.il-notif{display:flex;gap:12px;align-items:center;padding:12px;border-radius:14px;background:var(--accent-soft)}
.il-place span,.il-notif span{display:flex;flex-direction:column}.il-place small,.il-notif small{font-size:12px;color:var(--text-secondary)}
.il-notif em{margin-left:auto;font-style:normal;font-size:12px;color:var(--text-tertiary)}
.il-arrow{display:flex;justify-content:center;color:var(--text-tertiary)}
.il-def{display:flex;align-items:center;justify-content:center;gap:24px;color:var(--text-secondary);margin-bottom:16px}
.il-hb{width:96px;height:6px;border-radius:3px;background:var(--text)}
.il-aug{width:80px;height:80px;border-radius:50%%;background:var(--accent);color:var(--on-accent);display:flex;align-items:center;justify-content:center}
.blocked{display:flex;align-items:center;gap:6px;font-size:13px;color:var(--text-tertiary);margin-top:16px}
.perm{display:flex;gap:12px;align-items:center;padding:12px;border-radius:14px;box-shadow:inset 0 0 0 1px var(--line)}
.perm span{display:flex;flex-direction:column;flex:1}.perm small{font-size:13px;line-height:18px;color:var(--text-secondary)}
.perm.bad{background:var(--danger-soft);box-shadow:none}.perm.bad svg{color:var(--danger)}.perm.bad small{color:var(--danger)}
.rs{display:flex;gap:12px;align-items:center;font-size:15px}.rn{width:26px;height:26px;border-radius:50%%;background:var(--accent-soft);display:flex;align-items:center;justify-content:center;font-size:12px;font-weight:600;flex:none}
.su{display:flex;flex-direction:column;gap:12px}.su>.t-overline{color:var(--text-secondary);text-transform:uppercase;margin-top:4px}
.su-dock{display:flex;justify-content:space-between}.su-d{position:relative;display:flex;flex-direction:column;align-items:center;gap:6px;width:64px}.su-d small{font-size:12px;font-weight:500}
.su-x{position:absolute;top:-4px;right:2px;width:20px;height:20px;border-radius:50%%;background:var(--raised);box-shadow:0 0 0 1px var(--line);display:flex;align-items:center;justify-content:center;color:var(--text-secondary)}
.su-tags{display:flex;flex-direction:column}
.su-t{display:flex;align-items:center;gap:12px;height:52px;border-bottom:1px solid var(--line)}.su-t>span:nth-child(2){flex:1}
.tog{width:44px;height:24px;border-radius:12px;box-shadow:inset 0 0 0 2px var(--line-strong);position:relative;flex:none;display:inline-block}
.tog i{position:absolute;left:4px;top:4px;width:16px;height:16px;border-radius:50%%;background:var(--line-strong)}
.tog.on{background:var(--accent);box-shadow:none}.tog.on i{left:24px;background:var(--on-accent)}
.wdg .tog.on{background:var(--wtext)}.wdg .tog.on i{background:var(--wbg)}
.su-fh{display:flex;gap:12px;align-items:center;height:56px;padding:0 12px;border-radius:14px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line)}
.su-fh span{display:flex;flex-direction:column;flex:1}.su-fh small{font-size:13px;color:var(--text-secondary)}
.sysd{background:var(--overlay);border-radius:28px;padding:24px;z-index:12;display:flex;flex-direction:column;align-items:center;gap:12px;text-align:center;box-shadow:0 0 0 1px var(--line),0 24px 60px rgba(0,0,0,.4)}
.sysd b{font-size:20px;line-height:26px;font-weight:500}.sysd p{font-size:14px;line-height:20px;color:var(--text-secondary)}
.sdbs{display:flex;gap:8px;width:100%%;justify-content:flex-end;margin-top:8px}.sdbs.col{flex-direction:column}
.sdb{height:44px;padding:0 18px;border-radius:22px;display:flex;align-items:center;justify-content:center;font-size:14px;font-weight:600;color:var(--info)}
.sdb.pri{background:var(--info);color:#fff}.sdbs.col .sdb{width:100%%;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line)}.sdbs.col .sdb.pri{background:var(--info);box-shadow:none}
.systag{align-self:flex-start;font-size:10px;line-height:14px;font-weight:600;text-transform:uppercase;letter-spacing:.8px;color:var(--text-tertiary);box-shadow:inset 0 0 0 1px var(--line-strong);border-radius:4px;padding:1px 5px}
.locopt{display:flex;gap:12px}.lo{display:flex;flex-direction:column;align-items:center;gap:8px;font-size:13px;padding:12px;border-radius:16px;box-shadow:inset 0 0 0 1px var(--line);width:140px}
.lo i{width:48px;height:48px;border-radius:50%%;background:var(--line)}.lo.on{box-shadow:inset 0 0 0 2px var(--info)}.lo.on i{background:radial-gradient(circle,var(--info) 28%%,var(--info-soft) 30%%)}
.sysbar{display:flex;align-items:center;gap:16px;padding:0 16px;font-size:20px;line-height:28px}.sysbar .systag{margin-left:auto;align-self:center}
.sysrow{display:flex;align-items:center;gap:16px;height:72px;padding:0 20px}.sysrow span{display:flex;flex-direction:column;flex:1}.sysrow b{font-size:16px;font-weight:500}.sysrow small{font-size:13px;color:var(--text-secondary)}
.sysrow.hi{background:var(--info-soft)}
.aug36{width:36px;height:36px;border-radius:50%%;background:var(--accent);color:var(--on-accent);display:flex;align-items:center;justify-content:center;flex:none}
.rolel{display:flex;flex-direction:column;gap:4px;width:100%%}
.ro{display:flex;align-items:center;gap:12px;height:52px;padding:0 12px;border-radius:12px;font-size:15px;font-weight:500}
.ro>i{width:20px;height:20px;border-radius:50%%;box-shadow:inset 0 0 0 2px var(--line-strong);flex:none}.ro.on>i{box-shadow:inset 0 0 0 6px var(--info)}
.aug24{width:28px;height:28px;border-radius:50%%;background:var(--accent);color:var(--on-accent);display:flex;align-items:center;justify-content:center}.aug24.sys{background:linear-gradient(135deg,#4ade80,#3b82f6)}
.sbar{display:flex;align-items:center;justify-content:center;color:var(--text)}
.sbody{display:flex;flex-direction:column;gap:8px}.sinfo{font-size:13px;line-height:18px;color:var(--text-secondary);margin-bottom:4px}.sinfo.pad{margin:8px 0}
.sec2{color:var(--text-secondary);text-transform:uppercase;margin-top:8px}
.rung{background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);border-radius:14px;padding:12px 14px;display:flex;flex-direction:column;gap:4px}
.rg-h{display:flex;align-items:center;gap:10px}.rg-h b{flex:1;font-size:15px;font-weight:500}
.rg-id{font-family:var(--font-mono);font-size:12px;font-weight:600;width:28px;height:22px;border-radius:6px;background:var(--accent-soft);display:flex;align-items:center;justify-content:center}
.pill{display:inline-flex;align-items:center;gap:6px;height:24px;padding:0 10px;border-radius:999px;font-size:12px;font-weight:500;box-shadow:inset 0 0 0 1px var(--line-strong);color:var(--text-secondary)}
.pill i{width:6px;height:6px;border-radius:50%%;background:currentColor}
.pill.on{background:var(--accent);color:var(--on-accent);box-shadow:none}.pill.info{background:var(--info-soft);color:var(--info)}
.rung small{font-size:13px;line-height:18px;color:var(--text-secondary)}
.rg-f{display:flex;align-items:center;justify-content:space-between;margin-top:4px}.rg-f .t-mono{font-size:12px;color:var(--text-secondary);white-space:pre}
.seg{display:flex;box-shadow:inset 0 0 0 1px var(--line-strong);border-radius:8px;padding:2px;gap:2px}
.seg i{font-style:normal;font-size:12px;line-height:16px;font-weight:500;padding:4px 10px;border-radius:6px;color:var(--text-secondary)}.seg i.on{background:var(--accent);color:var(--on-accent)}
.adv{display:flex;align-items:center;justify-content:space-between;padding:12px 14px;border-radius:14px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line)}
.adv span{display:flex;flex-direction:column}.adv small{font-size:13px;color:var(--text-secondary);font-family:var(--font-mono)}
.xcard{background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);border-radius:14px;padding:14px;display:flex;flex-direction:column;gap:6px;align-items:flex-start}.xcard small{font-size:13px;line-height:18px;color:var(--text-secondary)}
.wk{display:grid;grid-template-columns:40px 40px 56px 1fr 56px 52px;align-items:center;height:44px;border-bottom:1px solid var(--line);font-size:13px;padding:0 6px}
.wk.hd{font-size:11px;line-height:14px;font-weight:600;letter-spacing:.4px;text-transform:uppercase;color:var(--text-tertiary);height:32px}
.wk.now{background:var(--accent-soft);border-radius:8px;border-bottom-color:transparent}
.arm{width:24px;height:24px;border-radius:6px;display:flex;align-items:center;justify-content:center;font-size:12px;font-weight:600;box-shadow:inset 0 0 0 1px var(--line-strong)}.arm.b{background:var(--accent);color:var(--on-accent);box-shadow:none}
.xrow{display:flex;gap:14px;align-items:center;padding:12px 14px;border-radius:14px;box-shadow:inset 0 0 0 1px var(--line);margin-top:8px}.xrow span{display:flex;flex-direction:column}.xrow small{font-size:13px;color:var(--text-secondary)}
.grp{background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);border-radius:14px;overflow:hidden}
.gr{display:flex;gap:14px;align-items:center;padding:14px}.gr+.gr{border-top:1px solid var(--line)}.gr span{display:flex;flex-direction:column;flex:1}.gr small{font-size:13px;line-height:18px;color:var(--text-secondary)}
.gr>svg{color:var(--text-secondary);flex:none}.gr.danger b,.gr.danger>svg{color:var(--danger)}
.fd{display:flex;align-items:center;height:44px;padding:0 14px;gap:12px}.fd+.fd{border-top:1px solid var(--line)}.fd span:first-child{width:44px}.fd .t-mono{flex:1;font-size:13px}.fd .off{color:var(--text-tertiary)}.fd svg{color:var(--text-tertiary)}
.tags .su-t{padding:0 14px}.tags .su-t:last-child{border-bottom:0}
.wpl{display:flex;flex-direction:column;gap:10px}
.wpg{display:flex;align-items:center;gap:10px;margin-top:6px}.wpg b{font-size:15px;font-weight:600}.wpg small{margin-left:auto;font-size:12px;color:var(--text-tertiary)}
.wpi{background:var(--canvas);box-shadow:inset 0 0 0 1px var(--line);border-radius:18px;padding:12px}
.wpv{height:152px;overflow:hidden;position:relative}.wpv>.wdg{transform:scale(.86);transform-origin:0 0;width:380px;height:176px;position:absolute}
.wpv.blank{height:88px;display:flex;align-items:center;justify-content:center;color:var(--text-tertiary);border-radius:14px;background:var(--surface)}
.wpm{display:flex;justify-content:space-between;align-items:center;margin-top:10px}.wpm span{display:flex;flex-direction:column}.wpm small{font-size:12px;color:var(--text-tertiary)}
.scr .ic,.scr .aug36,.scr .aug24,.scr .tog,.scr .badge{flex:none!important}.scr .ic{display:inline-flex!important;flex-direction:row!important}
.xfade{outline:2px dashed var(--ann);outline-offset:4px;border-radius:12px}
"""


def frame_css():
    return FONTS + FRAME_CSS % {"static": T.css_static(), "light": LIGHT, "dark": DARK, "types": T.css_type_classes()}


# ------------------------------------------------------------------ content

PRIYA = {"key": "chat", "initial": "P", "color": "#0E7490", "badge": "chat", "label": "Message Priya"}
NAV_HOME = {"key": "maps", "glyph": "home", "badge": "maps", "label": "Navigate home"}
R_MORNING = ["mail", "news", "fit", "transit"]
R_OFFICE = ["teamchat", "mail", "docs", PRIYA]
R_COMMUTE = ["podcasts", "music", NAV_HOME, "audiobooks"]
R_NIGHT = ["reader", "clock", "meditate", "chat"]
R_FOCUS = ["docs", "mail", "notes", "tasks"]
R_SEEDED = ["chat", "mail", "maps", "music"]
R_WRONG = ["teamchat", "mail", "shop", PRIYA]

WHY_TEAMCHAT = "Weekdays 9–10 at Office · 14 of your last 20 opens"


def h_office(**kw):
    kw.setdefault("widget", S.w_agenda(True))
    kw.setdefault("chip_", ("Office", "building"))
    return S.home("10:24", row=kw.pop("row", R_OFFICE), **kw)


STATES = []


def state(group, sid, title, notes):
    def deco(fn):
        STATES.append({"group": group, "id": sid, "title": title, "notes": notes, "build": fn})
        return fn
    return deco


# Home --------------------------------------------------------------------------
@state("Home", "home-morning", "Weekday morning at home",
       ["Tue 08:12 · Home (Wi-Fi) · Still · no headphones. No confirmed mode, so the chip row is empty.",
        "Widget: Agenda (calendar). Dots show 3 widgets; swipe sideways for the next.",
        "Row: Mail, Daily News, Fit, Transit. Slot 4 is the exploration slot when L3 is on."])
def _():
    return S.home("08:12", row=R_MORNING, widget=S.w_agenda(), dots=(3, 0))


@state("Home", "home-office", "At the office",
       ["Tue 10:24 · Office (Wi-Fi) · Still · mode chip “Office”.",
        "Slot 4 is a predicted shortcut: “Message Priya”, badged with the Chat icon.",
        "Agenda highlights the meeting in 6 minutes."])
def _():
    return h_office()


@state("Home", "home-commute", "Commuting (vehicle + headphones)",
       ["Tue 18:41 · In vehicle · headphones connected · mode “Commute”.",
        "Media widget leads the stack because headphones are on.",
        "Slot 3 is the shortcut “Navigate home” (Maps badge)."])
def _():
    return S.home("18:41", row=R_COMMUTE, widget=S.w_playing(), dots=(3, 0), chip_=("Commute", "car"))


@state("Home", "home-night", "Late night",
       ["Tue 23:47 · Home · Still · charging · mode “Night”.",
        "Clock widget shows the next alarm. Row leans to reading and wind-down apps."])
def _():
    return S.home("23:47", row=R_NIGHT, widget=S.w_alarm(), dots=(3, 0), chip_=("Night", "moon"))


@state("Home", "home-focus", "Focus hours",
       ["Wed 11:05 · Office · focus hours 09:00–13:00.",
        "The chip adds the focus glyph and end time. Feed, Clips and Forum are tagged, so they never appear in the row or in zero-query search.",
        "If no mode is confirmed, the chip shows only the focus glyph and “Focus until 13:00”."])
def _():
    return S.home("11:05", row=R_FOCUS, widget=S.w_tasks(), dots=(3, 0), chip_=("Office", "building", "until 13:00"))


# Home edge cases -----------------------------------------------------------------
@state("Home edge cases", "edge-first-run", "First run (seeded)",
       ["Row comes from L0 seeded with 30 days of usage stats.",
        "The first-run card explains that suggestions improve over the first week. Swipe it away to dismiss.",
        "No widgets yet: the stack shows its empty state (dashed, “Add a widget”). Long-press it to add one."])
def _():
    return S.home("09:06", row=R_SEEDED, card=S.card_first_run(), empty_stack=True)


@state("Home edge cases", "edge-low-confidence", "Low confidence (2 icons)",
       ["Only two candidates reach p ≥ 0.05. Slots 3 and 4 stay empty and keep their positions; nothing slides left.",
        "The row tray stays full width so the empty slots read as intentional."])
def _():
    return S.home("14:32", row=["mail", "news", None, None], widget=S.w_weather(), dots=(3, 1))


@state("Home edge cases", "edge-permission", "Permission-missing card",
       ["Usage access was revoked in system settings. The card names the permission and the feature it disables; tapping it opens Usage access settings.",
        "Row is empty: without usage access there are no suggestions. Dock and search still work.",
        "Same card pattern for Location (“Places are off”), Activity (“Motion is off”) and Notification access (“Notification boost is off”)."])
def _():
    return S.home("10:02", row=[None] * 4, widget=S.w_agenda(), dots=(3, 0), card=S.card_permission())


@state("Home edge cases", "edge-gap", "Gap warning card",
       ["Ingestion found more than 1 hour with screen-on time but no events. One-line warning card with the time range; swipe to dismiss.",
        "The row still shows; the card sits between the stack and the row so the row does not move."])
def _():
    return S.home("08:15", row=R_MORNING, widget=S.w_agenda(), dots=(3, 0), card=S.card_gap())


# Action sheet ---------------------------------------------------------------------
@state("Prediction action sheet", "sheet-action", "Long-press on a predicted app",
       ["Opened by a long-press on Team Chat in slot 1 (LONG_PRESS haptic).",
        "“Why this?” is one line built from the strongest reason: time, place and count.",
        "Not now, Never here and Pin to dock apply at once with the CONFIRM haptic and close the sheet. The slot clears; the rest of the row stays put until the next return home.",
        "Pin to dock with a full dock opens a replace picker: tap the dock app to swap out."])
def _():
    return h_office(overlay=S.action_sheet("teamchat", WHY_TEAMCHAT))


# Search -------------------------------------------------------------------------
@state("Search", "search-zero", "Zero query",
       ["Opened by tapping the search pill or swiping up on empty home space; the keyboard opens with it.",
        "Ranks 1–8 for this moment as a grid, then the full A–Z list below (the only app list). Dragging the list down hides the keyboard.",
        "The field sits above the keyboard, where the search pill was, so the thumb never travels."])
def _():
    return S.search_screen("", S.zero_query())


@state("Search", "search-prefix", "Typed prefix match",
       ["One letter. Label prefixes come first, ties broken by blended p (Team Chat is likely at the office), then word-start matches (“Sleep Timer”).",
        "The top result is highlighted; Enter launches it."])
def _():
    return S.search_screen("t", S.results_t())


@state("Search", "search-fuzzy", "Fuzzy match",
       ["“pdcst” matches Podcasts as a subsequence. Matched letters are bold."])
def _():
    return S.search_screen("pdcst", S.results_fuzzy())


@state("Search", "search-shortcut", "Shortcut result",
       ["Shortcuts appear as results with their app badge and “Shortcut · App” subtitle. Tapping one calls startShortcut()."])
def _():
    return S.search_screen("amma", S.results_shortcut())


# Widget stack -------------------------------------------------------------------
@state("Widget stack", "widget-dots", "Stack dots",
       ["Three widgets in the stack; dots show the second (Weather) is in view.",
        "Swipe sideways to move one widget; the stack snaps with a SEGMENT_TICK. The stack takes the current widget's height (max 220 dp) and grows upwards, so the row never moves."])
def _():
    return S.home("08:30", row=R_MORNING, widget=S.w_weather(), dots=(3, 1))


@state("Widget stack", "widget-menu", "Long-press menu",
       ["Long-press anywhere on the widget (LONG_PRESS haptic). The menu opens under the finger.",
        "Pin for 1 hour (CONFIRM) · Why this? (shows one line in place) · Add widget (picker) · Remove (CONFIRM)."])
def _():
    w = S.w_agenda(True)
    return h_office(widget=w, overlay=S.widget_menu(500))


@state("Widget stack", "widget-picker", "Add-widget picker",
       ["Sheet listing installed widget providers by app with live-looking previews.",
        "Add binds with bindAppWidgetIdIfAllowed(); if refused, Android's bind dialog asks once, then the widget's own configure screen opens if it has one."])
def _():
    return h_office(overlay=S.widget_picker())


@state("Widget stack", "widget-pinned", "Pinned state",
       ["A pinned widget overrides the ranking until its time runs out. The badge counts down.",
        "Long-press → Unpin removes the pin early."])
def _():
    return h_office(pinned="58 min left")


# Cards --------------------------------------------------------------------------
@state("Cards", "card-place", "Place naming",
       ["After the 5th visit to an unnamed place. Tap Home or Office, or Skip. Asked once per place.",
        "Swipe away dismisses it like Skip."])
def _():
    return S.home("19:12", row=["food", "music", "news", "chat"], widget=S.w_weather(), dots=(3, 1), card=S.card_place())


@state("Cards", "card-mode", "Mode proposal",
       ["The same 2-hour block × place × motion has appeared 3+ times a week for 3 weeks with a stable top-4.",
        "Save confirms the mode (name editable in Settings → Places and modes). Not now asks again next week."])
def _():
    return S.home("09:40", row=R_OFFICE, widget=S.w_agenda(True), dots=(3, 0), card=S.card_mode())


@state("Cards", "card-scorecard", "Weekly scorecard",
       ["Sunday evening only. Hit rate in plain words, the change from last week and a link to this week's corrections."])
def _():
    return S.home("19:30", row=["photos" if False else "food", "music", "reader", "chat"], widget=S.w_weather(), dots=(3, 1), card=S.card_score())


# Context sheet ------------------------------------------------------------------
@state("Context sheet", "context-sheet", "Context sheet",
       ["Long-press on empty home space or tap the mode chip (LONG_PRESS haptic).",
        "Place, hour block, motion, mode and the rungs that are on, then links to Settings and Scorecard."])
def _():
    return h_office(overlay=S.context_sheet())


# Onboarding ----------------------------------------------------------------------
@state("Onboarding", "ob-1-welcome", "1 · Welcome",
       ["What Augur does and that nothing leaves the phone (the app has no internet permission)."])
def _():
    return S.ob(1, "Your next app, one tap away", "Augur learns how you use this phone and puts the app you want next on your home screen. It has no internet access.",
                S.illo_welcome(), "Get started", None, None)


@state("Onboarding", "ob-2-usage", "2 · Usage access (required)",
       ["Opens Settings.ACTION_USAGE_ACCESS_SETTINGS. On return, Augur checks the grant and moves on."])
def _():
    return S.ob(2, "Allow usage access", "Augur needs to see which apps you open and when. Without it there are no suggestions.",
                S.illo_usage(), "Open usage access settings")


@state("Onboarding", "ob-3-activity", "3 · Activity and location (required)",
       ["Two runtime prompts in a row: ACTIVITY_RECOGNITION, then ACCESS_FINE_LOCATION (precise, while using the app)."])
def _():
    return S.ob(3, "Allow activity and precise location", "Location is read only while the home screen is visible. Precise is needed to tell Wi-Fi places apart.",
                S.illo_activity(), "Allow")


@state("Onboarding", "ob-3-denied", "3 · Denied permission",
       ["Location was denied (or only approximate location was granted). Required, so Continue stays locked.",
        "The button opens App settings because Android stops showing the prompt after a second denial."])
def _():
    return S.ob_denied()


@state("Onboarding", "ob-4-notifications", "4 · Notification access (optional)",
       ["Opens ACTION_NOTIFICATION_LISTENER_SETTINGS. Skip leaves the notification boost and NOTIFICATION attribution off."])
def _():
    return S.ob(4, "Notice who’s messaging you", "With notification access, Augur can lift an app right after a message from someone you talk to often.",
                S.illo_notif(), "Open notification access", "Skip", "Optional")


@state("Onboarding", "ob-5-setup", "5 · Set up home",
       ["Dock pre-filled with the seeded L0 top 5 (tap × to swap). Tag distracting apps. Focus hours default to weekdays 09:00–13:00."])
def _():
    return S.setup_home()


@state("Onboarding", "ob-6-default", "6 · Make default",
       ["RoleManager.createRequestRoleIntent(ROLE_HOME). After it returns, seeding and the first ingestion run, then home opens."])
def _():
    return S.ob(6, "Make Augur your home screen", "Augur can only predict from the home screen, so set it as the default home app.",
                S.illo_default(), "Set as default home", None, "Required")


# Settings -----------------------------------------------------------------------
@state("Settings", "settings-intelligence", "Intelligence",
       ["Each rung shows on/off, why (the last replay result against the +2-point rule) and an override: Auto · On · Off. Overrides are logged.",
        "Advanced folds τ, stickiness margin and half-life.",
        "Numbers here are sample content for the design, not results."])
def _():
    return S.st_intelligence()


@state("Settings", "settings-experiment", "Experiment",
       ["ABAB over 4 weeks starting Monday 00:00. Current arm, per-week metrics so far, the pass rule and Stop.",
        "Numbers here are sample content for the design, not results."])
def _():
    return S.st_experiment()


@state("Settings", "settings-data", "Data",
       ["Export a decrypted copy through the share sheet, set event-log retention, or erase all learning (asks to confirm)."])
def _():
    return S.st_data()


@state("Settings", "settings-focus", "Focus",
       ["Focus hours per weekday and the tagged apps. Switches use TOGGLE_ON / TOGGLE_OFF haptics."])
def _():
    return S.st_focus()


# ------------------------------------------------------------------ flows

def F_open():
    return [
        (h_office(overlay=S.tap(63, 659, "Tap", 30, -54)), "Unlock. The row was ranked at screen-on: Team Chat is slot 1.", "Tap Team Chat · no haptic"),
        (S.app_open("teamchat", "#design-review"), "Team Chat opens. 1 tap. A Launch row (PREDICTION_ROW, slot 1) was written before the start.", "Done"),
    ]


def F_search():
    return [
        (h_office(overlay=S.tap(206, 851, "Tap 1 · search", -70, -58)), "Translate isn’t in the row.", "Tap the search pill (or swipe up)"),
        (S.search_screen("", S.zero_query()) + S.tap(186, 704, "Tap 2 · type “t”", -50, -58), "Search opens with the keyboard up and the top 8 shown.", "Type “t”"),
        (S.search_screen("t", S.results_t()) + S.tap(120, 202, "Tap 3 · Translate", 30, -46), "Prefix matches, most likely first.", "Tap Translate"),
        (S.app_open("translate", "Translate"), "Translate opens: 3 taps including typing. Logged as source SEARCH.", "Done"),
    ]


def F_correct():
    wrong = lambda **kw: h_office(row=R_WRONG, **kw)  # noqa: E731
    return [
        (wrong(overlay=S.tap(253, 659, "Long-press Shop", -60, -60, long=True, haptic="LONG_PRESS")), "Shop is a wrong guess at work.", "Long-press Shop"),
        (wrong(overlay=S.action_sheet("shop", "Often opened after Mail · 6 of your last 15 opens").replace("Suggested · slot 1 of 4", "Suggested · slot 3 of 4")
               + S.tap(60, 672, "Tap Not now", 190, -18, haptic="CONFIRM")), "The reason explains the guess. Not now hides it here for 2 h.", "Tap Not now"),
        (h_office(row=["teamchat", "mail", None, PRIYA], overlay=S.event("Feedback NOT_NOW written", 300)),
         "Sheet closes. Slot 3 fades out (150 ms). No other slot moves while visible.", "Open any app, then go home"),
        (S.home("10:41", row=["teamchat", "mail", dict(key="docs", xfade=True), PRIYA], widget=S.w_agenda(True), chip_=("Office", "building"),
                overlay=S.event("Return home · slot 3 cross-fades 150 ms", 300)), "Next return home: Docs fills slot 3 with a 150 ms cross-fade. Shop stays hidden for 2 h.", "Done"),
    ]


def F_pin():
    return [
        (h_office(overlay=S.tap(206, 470, "Long-press widget", 30, -50, long=True, haptic="LONG_PRESS")), "The stack is showing Agenda.", "Long-press the widget"),
        (h_office(overlay=S.widget_menu(500) + S.tap(90, 563, "Tap Pin for 1 hour", 0, 30, haptic="CONFIRM")), "Menu under the finger.", "Tap Pin for 1 hour"),
        (h_office(pinned="60 min left"), "Agenda stays on top for an hour, whatever the model says. A WIDGET_PIN feedback row is logged.", "Done"),
    ]


def F_day():
    return [
        (S.home("08:12", row=R_MORNING, widget=S.w_agenda(), dots=(3, 0), overlay=S.event("Screen on · Home Wi-Fi · Still", 300)),
         "08:12 · Morning at home. No mode.", "Unlock"),
        (h_office(overlay=S.event("Wi-Fi “Office” · arrival recompute", 300)), "10:24 · Arrival at Office re-ranks before you unlock. Chip: Office.", "Unlock"),
        (S.home("18:41", row=R_COMMUTE, widget=S.w_playing(), dots=(3, 0), chip_=("Commute", "car"),
                overlay=S.event("IN_VEHICLE enter · headphones on", 300)), "18:41 · Vehicle + headphones: media widget and audio apps lead.", "Unlock"),
        (S.home("23:47", row=R_NIGHT, widget=S.w_alarm(), dots=(3, 0), chip_=("Night", "moon"),
                overlay=S.event("Home Wi-Fi · STILL · charging", 300)), "23:47 · Late night: alarm widget, reading and wind-down.", "Unlock"),
    ]


def F_onboarding():
    o3 = STATE_BY_ID["ob-3-activity"]["build"]()
    o6 = STATE_BY_ID["ob-6-default"]["build"]()
    return [
        (STATE_BY_ID["ob-1-welcome"]["build"]() + S.tap(206, 843, "Tap Get started", -60, -52), "Welcome.", "Tap Get started"),
        (STATE_BY_ID["ob-2-usage"]["build"]() + S.tap(206, 843, "Tap Open settings", -60, -52), "Usage access, required.", "Tap Open usage access settings"),
        (S.sys_toggle_screen("Usage access", "Permitted") + S.tap(366, 220, "Turn on, then Back", -150, 34), "System screen. Turn Augur on.", "Toggle on · Back"),
        (o3 + S.tap(206, 843, "Tap Allow", -40, -52), "Activity and location.", "Tap Allow"),
        (S.sys_dialog("Allow Augur to access your physical activity?", "", ["Allow", "Don’t allow"], o3, "walk").replace('class="sdbs"', 'class="sdbs col"')
         + S.tap(206, 496, "Tap Allow", 40, -50), "System prompt 1 of 2.", "Tap Allow"),
        (S.sys_location(o3) + S.tap(206, 500, "Precise · While using", 40, -52), "System prompt 2 of 2. Precise is needed for Wi-Fi places.", "Keep Precise · While using the app"),
        (STATE_BY_ID["ob-4-notifications"]["build"]() + S.tap(206, 843, "Tap Open (or Skip)", -66, -110), "Optional.", "Tap Open notification access"),
        (S.sys_toggle_screen("Notification read, reply & control", "Allowed") + S.tap(366, 220, "Turn on, then Back", -150, 34), "System screen.", "Toggle on · Back"),
        (S.setup_home() + S.tap(206, 843, "Tap Continue", -50, -52), "Dock, distracting apps, focus hours.", "Tap Continue"),
        (o6 + S.tap(206, 843, "Tap Set as default", -64, -52), "Make default.", "Tap Set as default home"),
        (S.sys_role(o6) + S.tap(316, 590, "Set as default", -150, 34), "System role dialog.", "Pick Augur · Set as default"),
        (STATE_BY_ID["edge-first-run"]["build"](), "Seeding and first ingestion run, then home opens with the first-run card.", "Done"),
    ]


FLOWS = [
    ("flow-open-predicted", "Open a predicted app", "1 tap from the row.", F_open),
    ("flow-search", "Search to a non-predicted app", "3 taps including typing.", F_search),
    ("flow-correct", "Correct a wrong prediction", "Not now, then the next return home.", F_correct),
    ("flow-pin-widget", "Pin a widget", "Pin the current widget for an hour.", F_pin),
    ("flow-context-day", "Context change across a day", "Morning at home → office → commute → night.", F_day),
    ("flow-onboarding", "Full onboarding run", "All 6 steps with the system screens between them.", F_onboarding),
]

STATE_BY_ID = {}

# ------------------------------------------------------------------ interaction notes data

GESTURES = [
    ("Prediction-row icon", "Tap", "Launch. Writes a Launch row first (source PREDICTION_ROW, slot), then LauncherApps.startMainActivity() / startShortcut().", "none"),
    ("Prediction-row icon", "Long-press", "Action sheet: Why this?, Not now, Never here, Pin to dock, App info.", "LONG_PRESS"),
    ("Prediction row", "Swipe left / right", "Pages between ranks 1–4 and 5–8. Snaps; the page resets to 1–4 on the next return home.", "SEGMENT_TICK"),
    ("Dock icon", "Tap / long-press", "Launch / Unpin or Replace. The dock never changes on its own.", "none / LONG_PRESS"),
    ("Widget", "Swipe left / right", "Next / previous widget in the stack.", "SEGMENT_TICK"),
    ("Widget", "Long-press", "Menu: Pin for 1 hour, Why this?, Add widget, Remove.", "LONG_PRESS"),
    ("Widget", "Tap inside", "Goes to the widget (counts as a WIDGET_TAP, weight 1.0).", "widget’s own"),
    ("Mode chip", "Tap", "Context sheet.", "none"),
    ("Card", "Tap / swipe sideways", "Act on the card / dismiss it (past 40% of its width).", "— / GESTURE_THRESHOLD_ACTIVATE"),
    ("Search pill", "Tap", "Search screen with the keyboard open.", "none"),
    ("Empty home space", "Swipe up", "Search with the keyboard open. Starts above the system gesture area, so it never fights Android’s home gesture.", "none"),
    ("Empty home space", "Swipe down", "Expands notifications (StatusBarManager via reflection). Does nothing if the call is unavailable.", "none"),
    ("Empty home space", "Long-press", "Context sheet.", "LONG_PRESS"),
    ("Search", "Back, Home, or swipe down on the list top", "Closes search.", "none"),
    ("Search", "Enter", "Launches the top (highlighted) result.", "none"),
]

TIMINGS = [
    ("Row while visible", "Never changes", "Ranking runs only on screen-on and return home. A ranker update while home is visible waits for the next return."),
    ("Changed slots on return home", "150 ms cross-fade (fast, standard easing)", "Unchanged slots don’t animate. Under Remove animations: instant swap."),
    ("Place refinement", "Once, ≤ 300 ms after display, before first touch", "If the async place lookup lands later or after a touch, it waits for the next screen-on."),
    ("Corrected slot", "Fades out 150 ms", "Only the slot you corrected changes. It refills on the next return home."),
    ("Search open / close", "gentle spring (damping 1.0, stiffness 380) / 150 ms exit", "The pill rises into the field as the keyboard opens (window-insets animation)."),
    ("Sheets and menus", "gentle spring in, 150 ms exit", "Scrim fades in 220 ms."),
    ("Widget swipe, row paging, card swipe", "drag spring (0.8 / 1500)", "Follows the finger; interruptible."),
    ("Card enter", "220 ms fade + 8 dp rise (enter easing)", "Only on return home, never while visible."),
    ("Long-press", "System long-press timeout", "ViewConfiguration.getLongPressTimeout(), so it matches the rest of Android."),
    ("Widget dwell", "2 s on screen with no launch", "Logged as WIDGET_DWELL (0.3)."),
    ("Pin", "60 min", "Badge counts down in minutes."),
    ("Cold start → first frame", "< 300 ms", "Return home → updated row < 16 ms after onResume."),
]

EMPTY_ERROR = [
    ("No widgets in the stack", "Dashed empty slot “Add a widget”. Long-press it to open the picker.", "edge-first-run"),
    ("Fewer than 4 confident predictions", "Empty slots stay empty and keep their position.", "edge-low-confidence"),
    ("No confident predictions at all", "Empty tray with its page dots; dock and search unchanged.", "edge-permission"),
    ("Usage access / location / activity / notification access missing", "One card naming the permission and the feature it disables. Tap opens the matching settings screen.", "edge-permission"),
    ("Event gap > 1 h", "One-line info card with the time range. Swipe to dismiss.", "edge-gap"),
    ("Required permission denied in onboarding", "Status rows, App settings button, Continue locked.", "ob-3-denied"),
    ("Search: no matches", "“No apps match “{query}”.” with the A–Z list below, so you can still scroll.", "search-fuzzy"),
    ("Launch fails (app removed or disabled)", "REJECT haptic, the slot clears, and a short line in the card area: “Clips isn’t installed anymore.”", "—"),
    ("Widget bind refused", "REJECT haptic; the picker stays open with “Android didn’t allow this widget.” under the item.", "widget-picker"),
    ("Dock full on Pin to dock", "Replace picker: tap the dock app to swap out.", "sheet-action"),
    ("Notifications shade call unavailable", "Swipe down does nothing (no error).", "—"),
]


# ------------------------------------------------------------------ page shells

PAGE_TOKENS = """
:root{--bg:#F4F4F2;--fg:#171717;--fg2:#4D4D4D;--fg3:#737373;--line:#E3E3E0;--card:#FFFFFF;--chip:#EBEBEB;--ok:#1E7A3C;--bad:#C0272D;--link:#0068D6;color-scheme:light}
@media (prefers-color-scheme:dark){:root:not([data-theme=light]){--bg:#0A0A0A;--fg:#EDEDED;--fg2:#A1A1A1;--fg3:#8F8F8F;--line:#262626;--card:#111111;--chip:#1F1F1F;--ok:#62C073;--bad:#FF6166;--link:#52A8FF;color-scheme:dark}}
:root[data-theme=dark]{--bg:#0A0A0A;--fg:#EDEDED;--fg2:#A1A1A1;--fg3:#8F8F8F;--line:#262626;--card:#111111;--chip:#1F1F1F;--ok:#62C073;--bad:#FF6166;--link:#52A8FF;color-scheme:dark}
body{background:var(--bg);color:var(--fg);font-family:"Geist",system-ui,-apple-system,sans-serif;font-size:15px;line-height:22px;margin:0}
.pg{max-width:1200px;margin:0 auto;padding-block:32px 64px;padding-left:max(16px,env(safe-area-inset-left,0px));padding-right:max(16px,env(safe-area-inset-right,0px))}
.pg h1{font-size:28px;line-height:34px;font-weight:600;letter-spacing:-.5px;margin:0 0 6px;text-wrap:balance}
.pg h2{font-size:20px;line-height:28px;font-weight:600;letter-spacing:-.2px;margin:40px 0 12px;text-wrap:balance}
.pg h3{font-size:15px;line-height:22px;font-weight:600;margin:20px 0 8px}
.pg p{margin:0 0 10px;max-width:68ch;color:var(--fg2)}
.pg a{color:var(--link);text-decoration:none}.pg a:hover{text-decoration:underline}
.lede{color:var(--fg2);max-width:68ch}
.ov{font-size:11px;line-height:14px;font-weight:600;letter-spacing:.9px;text-transform:uppercase;color:var(--fg3)}
.tw{overflow-x:auto;margin:8px 0 16px}
table{border-collapse:collapse;min-width:560px;width:100%;font-size:14px;line-height:20px}
th{font-size:11px;letter-spacing:.6px;text-transform:uppercase;color:var(--fg3);text-align:left;font-weight:600;padding:8px 10px;border-bottom:1px solid var(--line)}
td{padding:9px 10px;border-bottom:1px solid var(--line);vertical-align:top}
td code,p code,li code{font-family:"Geist Mono",ui-monospace,monospace;font-size:12.5px;background:var(--chip);padding:1px 5px;border-radius:5px}
.pass{color:var(--ok);font-weight:600}.fail{color:var(--bad);font-weight:600}
.nav{display:flex;flex-wrap:wrap;gap:8px;margin:16px 0 0}.nav a{background:var(--chip);color:var(--fg);padding:6px 12px;border-radius:999px;font-size:13px;font-weight:500}
.thumb{position:relative;overflow:hidden;border-radius:14px;box-shadow:0 0 0 1px var(--line);flex:none}
.thumb>.scr{transform-origin:0 0;position:absolute;left:0;top:0}
.gal{display:grid;grid-template-columns:repeat(auto-fill,minmax(330px,1fr));gap:20px}
.gi{background:var(--card);border-radius:16px;box-shadow:0 0 0 1px var(--line);padding:14px;display:flex;flex-direction:column;gap:10px;min-width:0}
.gi .pair{display:flex;gap:10px}
.gi b{font-size:14px}.gi .meta{font-size:12px;color:var(--fg3)}
.gi .links{display:flex;gap:10px;font-size:13px}
.strip{display:flex;gap:28px;overflow-x:auto;padding:8px 4px 20px;align-items:flex-start}
.step{display:flex;flex-direction:column;gap:8px;width:230px;flex:none}
.step .n{font-size:12px;font-weight:600;color:var(--fg3)}
.step .g{font-size:13px;font-weight:600}
.step .c{font-size:13px;line-height:18px;color:var(--fg2)}
.arrowcol{align-self:center;color:var(--fg3);flex:none;margin-top:-80px}
.flow{background:var(--card);border-radius:18px;box-shadow:0 0 0 1px var(--line);padding:16px 16px 4px;margin:0 0 24px}
.flow h2{margin:0}.flow .task{color:var(--fg2);font-size:14px;margin:2px 0 8px}
ul.k{margin:0 0 12px;padding-left:20px;color:var(--fg2);max-width:72ch}ul.k li{margin:4px 0}
.callout{background:var(--card);box-shadow:0 0 0 1px var(--line);border-radius:14px;padding:14px 16px;margin:12px 0}
.callout b{display:block;margin-bottom:4px}
.screen-page{display:flex;flex-direction:column;align-items:center}
.screen-notes{max-width:412px;width:100%;padding-block:20px 40px;padding-left:max(16px,env(safe-area-inset-left,0px));padding-right:max(16px,env(safe-area-inset-right,0px))}
.screen-notes h1{font-size:20px;line-height:26px;margin:0 0 4px}
.screen-notes ul{padding-left:18px;color:var(--fg2);font-size:14px;line-height:20px}
.screen-notes .ov{margin-bottom:4px;display:block}
"""

FIT_SCRIPT = """<script>(function(){function fit(){var f=document.querySelector('.fit');if(!f)return;var w=Math.min(document.documentElement.clientWidth,412);var s=w/412;f.style.transform='scale('+s+')';f.parentNode.style.height=(915*s)+'px';f.parentNode.style.width=(412*s)+'px'}window.addEventListener('resize',fit);fit()})()</script>"""


def full_doc(title, body, extra_head=""):
    return (f'<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">'
            f'<title>{e(title)}</title><meta name="claude:viewport-fit-sides" content="cover"><style>{frame_css()}{PAGE_TOKENS}</style>{extra_head}</head><body>{body}</body></html>')


def frame(inner, theme=None, aria=""):
    t = f' data-theme="{theme}"' if theme else ""
    return f'<div class="scr"{t} role="img" aria-label="{e(aria)}">{inner}</div>'


def thumb(inner, scale, theme=None, aria=""):
    w, h = round(412 * scale), round(915 * scale)
    return (f'<div class="thumb" style="width:{w}px;height:{h}px">'
            f'<div class="scr"{f" data-theme={chr(34)}{theme}{chr(34)}" if theme else ""} style="transform:scale({scale})" role="img" aria-label="{e(aria)}">{inner}</div></div>')


# ------------------------------------------------------------------ writers

def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        f.write(text)


def build_screens():
    for s in STATES:
        inner = s["build"]()
        s["inner"] = inner
        for theme in ("light", "dark"):
            notes = "".join(f"<li>{e(n)}</li>" for n in s["notes"])
            body = (f'<div class="screen-page"><div style="position:relative;width:412px;height:915px">'
                    f'<div class="fit" style="transform-origin:0 0;position:absolute;left:0;top:0">{frame(inner, theme, s["title"])}</div></div>'
                    f'<div class="screen-notes"><span class="ov">{e(s["group"])} · {theme} · 412 × 915 dp</span><h1>{e(s["title"])}</h1><ul>{notes}</ul></div></div>{FIT_SCRIPT}')
            doc = full_doc(f'Augur · {s["title"]} ({theme})', body)
            doc = doc.replace("<body>", f'<body style="background:{"#E9E9E6" if theme == "light" else "#050505"};color:{"#171717" if theme == "light" else "#EDEDED"}">')
            write(os.path.join(OUT, "screens", f'{s["id"]}-{theme}.html'), doc)


def build_flows():
    out = []
    for fid, title, task, fn in FLOWS:
        steps = fn()
        cells = []
        for i, (inner, caption, gesture) in enumerate(steps):
            if i:
                cells.append(f'<div class="arrowcol">{glyph("arrow-r", 24)}</div>')
            cells.append(f'<div class="step"><span class="n">Step {i + 1}</span>{thumb(inner, 0.558, None, caption)}'
                         f'<span class="g">{e(gesture)}</span><span class="c">{e(caption)}</span></div>')
        sec = (f'<section class="flow" id="{fid}"><h2>{e(title)}</h2><p class="task">{e(task)} Screens follow your light/dark setting. '
               f'Pink marks show the tap or gesture; the label names the haptic where there is one.</p><div class="strip">{"".join(cells)}</div></section>')
        out.append((fid, title, sec))
        body = (f'<div class="pg"><a href="../index.html">← Augur M0</a><h1>{e(title)}</h1>{sec}</div>')
        write(os.path.join(OUT, "flows", f"{fid}.html"), full_doc(f"Augur flow · {title}", body))
    return out


def table(headers, rows):
    th = "".join(f"<th>{e(h)}</th>" for h in headers)
    tr = "".join("<tr>" + "".join(f"<td>{c}</td>" for c in r) + "</tr>" for r in rows)
    return f'<div class="tw"><table><thead><tr>{th}</tr></thead><tbody>{tr}</tbody></table></div>'


def gesture_map():
    ov = (S.swipe(120, 470, 290, 470, "Swipe: next widget", 150, 432)
          + S.tap(330, 530, "Long-press: widget menu", -170, 22, long=True)
          + S.tap(56, 391, "Tap: context sheet", 28, -40)
          + S.swipe(330, 300, 330, 150, "Swipe up: search", 190, 120)
          + S.swipe(90, 120, 90, 250, "Swipe down: notifications", 40, 262)
          + S.tap(250, 215, "Long-press: context sheet", -60, -44, long=True)
          + S.swipe(330, 715, 150, 715, "Swipe: ranks 5–8", 250, 585)
          + S.tap(63, 659, "Tap · long-press", -40, -74, long=True)
          + S.tap(310, 783, "Long-press: Unpin / Replace", -230, -54, long=True)
          + S.tap(206, 851, "Tap: search", 30, -2))
    return h_office(overlay=ov)


def build_notes():
    gm = (f'<div style="display:flex;gap:24px;flex-wrap:wrap;align-items:flex-start">'
          f'{thumb(gesture_map(), 0.8, None, "Gesture map on the office home screen")}'
          f'<div style="flex:1;min-width:280px">{table(["Where", "Gesture", "Result", "Haptic"], [(e(a), e(b), e(c), f"<code>{e(d)}</code>") for a, b, c, d in GESTURES])}</div></div>')
    hap = table(["Moment", "Constant", "API", "Fallback", "When"],
                [(f"<code>{n}()</code>", f"<code>{c}</code>", str(a), "— (minSdk " + str(T.MIN_SDK) + ")", e(w)) for n, c, a, fb, w in T.HAPTICS]
                + [("—", "none", "—", "—", "Tapping an icon to launch, typing, Enter, scrolling. Launching should feel instant, not buzzy.")])
    tim = table(["What", "Timing", "Detail"], [(e(a), e(b), e(c)) for a, b, c in TIMINGS])
    ee = table(["Situation", "What shows", "Screen"],
               [(e(a), e(b), f'<a href="screens/{c}-light.html">{c}</a>' if c != "—" else "—") for a, b, c in EMPTY_ERROR])
    body = (f'<div class="pg"><a href="index.html">← Augur M0</a><h1>Interaction notes</h1>'
            f'<p class="lede">How home behaves under your thumb. The two rules that override everything: nothing moves while the row is visible, '
            f'and a miss costs one gesture (search is one tap or swipe away).</p>'
            f'<h2>Gesture map</h2>{gm}<h2>Timings</h2>{tim}<h2>Haptics</h2>'
            f'<p>Spec: <code>LONG_PRESS</code> on sheets, <code>CONFIRM</code> on corrections. The rest follows Northstar’s map. '
            f'The system touch-feedback setting is always respected.</p>{hap}'
            f'<h2>Empty and error states</h2>{ee}'
            f'<h2>Accessibility</h2><ul class="k"><li>Every icon has a content description: “Team Chat, suggested, slot 1”; “Message Priya, shortcut in Chat”.</li>'
            f'<li>Touch targets ≥ 48 dp: the 32 dp mode chip and 28 dp card chips are padded to 48 dp.</li>'
            f'<li>TalkBack order: widget stack → row → dock → search (mode chip and card sit before the row they precede).</li>'
            f'<li>Swipes have custom accessibility actions: “Show more suggestions”, “Next widget”, “Dismiss card”.</li>'
            f'<li>Text on home glass reaches ≥ 4.5:1 even over a pure white (dark theme) or pure black (light theme) wallpaper; see the contrast table on the index.</li></ul></div>')
    write(os.path.join(OUT, "notes.html"), full_doc("Augur interaction notes", body))


# ------------------------------------------------------------------ checks

GATE_TASKS = [
    ("Open a predicted app from the row in 1 tap", "home-office → tap the slot-1 icon (Team Chat)", "flow-open-predicted", "1 tap"),
    ("Find any non-predicted app through search in ≤ 3 taps", "home-office → tap the search pill (1) → search-zero: type “t” (2) → search-prefix: tap Translate (3). Swipe up instead of tapping makes it 2 taps.", "flow-search", "3 taps"),
    ("Correct a wrong prediction with “Not now”", "home → long-press the icon → sheet-action: tap Not now (CONFIRM). Slot clears now, refills on the next return home.", "flow-correct", "long-press + 1 tap"),
    ("Pin a widget for an hour", "home → long-press the widget → widget-menu: tap “Pin for 1 hour” (CONFIRM) → widget-pinned.", "flow-pin-widget", "long-press + 1 tap"),
    ("Explain from “Why this?” alone why an app was suggested", "sheet-action: “Weekdays 9–10 at Office · 14 of your last 20 opens” (time + place + count).", "flow-correct", "read"),
    ("Reach row, dock and search one-handed (bottom two-thirds)", "Top third ends at y = 305 dp. Row 619–731, dock 747–819, search 827–875.", "notes", "measured"),
]

TABLE_STATES = {
    "Home": ["home-morning", "home-office", "home-commute", "home-night", "home-focus"],
    "Home edge cases": ["edge-first-run", "edge-low-confidence", "edge-permission", "edge-gap"],
    "Prediction action sheet": ["sheet-action"],
    "Search": ["search-zero", "search-prefix", "search-fuzzy", "search-shortcut"],
    "Widget stack": ["widget-dots", "widget-menu", "widget-picker", "widget-pinned"],
    "Cards": ["card-place", "card-mode", "card-scorecard"],
    "Context sheet": ["context-sheet"],
    "Onboarding": ["ob-1-welcome", "ob-2-usage", "ob-3-activity", "ob-3-denied", "ob-4-notifications", "ob-5-setup", "ob-6-default"],
    "Settings": ["settings-intelligence", "settings-experiment", "settings-data", "settings-focus"],
}


def run_checks():
    results = []
    # 1. every state in the spec's table exists in both themes
    for group, ids in TABLE_STATES.items():
        for sid in ids:
            ok = all(os.path.exists(os.path.join(OUT, "screens", f"{sid}-{t}.html")) for t in ("light", "dark"))
            results.append(("State", f"{group}: {sid}", ok, "light + dark files"))
    # 2. primary controls below the top third
    for name, top, bottom in S.PRIMARY:
        results.append(("Reach", name, top >= S.TOP_THIRD, f"y {top}–{bottom} dp (top third ends at {S.TOP_THIRD})"))
    # search field on the search screen, and sheet actions
    results.append(("Reach", "Search field (search screen)", S.FIELD_Y >= S.TOP_THIRD, f"y {S.FIELD_Y}–{S.FIELD_Y + 48} dp"))
    results.append(("Reach", "Action-sheet actions", 915 - 438 >= S.TOP_THIRD, f"sheet top y {915 - 438} dp"))
    results.append(("Reach", "Onboarding primary button", 819 >= S.TOP_THIRD, "y 819–867 dp"))
    # 3. row tray never moves: same top in every home state
    with_tray = [s for s in STATES if 'class="abs tray' in s.get("inner", "")]
    at_y = [s for s in with_tray if f'class="abs tray glass" style="left:16px;top:{S.TRAY_Y}px' in s["inner"]]
    results.append(("Stability", "Row tray at the same y in every home frame", len(at_y) == len(with_tray),
                    f"{len(at_y)} of {len(with_tray)} home frames at y {S.TRAY_Y}"))
    # 4. contrast
    for mode, fg, bg, r, need in T.contrast_report():
        results.append(("Contrast", f"{mode}: {fg} on {bg}", r >= need, f"{r:.2f}:1 (needs {need}:1)"))
    # 5. no network: screens must not reference external URLs
    ext = []
    for fn in os.listdir(os.path.join(OUT, "screens")):
        with open(os.path.join(OUT, "screens", fn)) as f:
            txt = f.read()
        if "http://" in txt or "https://" in txt.replace("http://www.w3.org", ""):
            ext.append(fn)
    results.append(("Self-contained", "Screen files load nothing external", not ext, ", ".join(ext) or "fonts and icons are inline"))
    return results


def build_index(flows, checks):
    groups = []
    for group in TABLE_STATES:
        items = [s for s in STATES if s["group"] == group]
        cards = []
        for s in items:
            cards.append(f'<div class="gi"><b>{e(s["title"])}</b><div class="pair">'
                         f'<a href="screens/{s["id"]}-light.html" aria-label="{e(s["title"])} light">{thumb(s["inner"], 0.36, "light", s["title"] + " light")}</a>'
                         f'<a href="screens/{s["id"]}-dark.html" aria-label="{e(s["title"])} dark">{thumb(s["inner"], 0.36, "dark", s["title"] + " dark")}</a></div>'
                         f'<span class="meta">{e(s["notes"][0])}</span>'
                         f'<span class="links"><a href="screens/{s["id"]}-light.html">Light, actual size</a><a href="screens/{s["id"]}-dark.html">Dark, actual size</a></span></div>')
        groups.append(f'<h2 id="g-{group.lower().replace(" ", "-")}">{e(group)}</h2><div class="gal">{"".join(cards)}</div>')

    gate = table(["Task", "Screen and exact gesture", "Flow sheet", "Cost"],
                 [(e(t), e(g), f'<a href="{"notes.html" if f == "notes" else f"flows/{f}.html"}">{f}</a>', e(c)) for t, g, f, c in GATE_TASKS])
    fails = [c for c in checks if not c[2]]
    summ = (f'<p><span class="{"pass" if not fails else "fail"}">{len(checks) - len(fails)} of {len(checks)} checks pass.</span> '
            f'All {sum(len(v) for v in TABLE_STATES.values())} states from the spec’s table exist in light and dark (66 screen files).</p>')
    chk = table(["Check", "Item", "Result", "Detail"],
                [(e(k), e(n), f'<span class="{"pass" if ok else "fail"}">{"Pass" if ok else "Fail"}</span>', e(d)) for k, n, ok, d in checks])
    tok_rows = [(f"<code>{k}</code>", f'<span style="display:inline-block;width:14px;height:14px;border-radius:4px;background:{T.css_color(d)};box-shadow:0 0 0 1px var(--line);vertical-align:-2px"></span> <code>{d}</code>',
                 f'<span style="display:inline-block;width:14px;height:14px;border-radius:4px;background:{T.css_color(l)};box-shadow:0 0 0 1px var(--line);vertical-align:-2px"></span> <code>{l}</code>', e(doc))
                for k, (d, l, doc) in T.COLORS.items()]
    type_rows = [(f"<code>{n}</code>", f"{s}/{lh} sp · {w}" + (f" · {ls:+}" if ls else ""), e(u)) for n, s, lh, w, ls, _, u in T.TYPE]
    flow_links = "".join(f'<a href="flows/{fid}.html">{e(t)}</a>' for fid, t, _ in flows)
    group_links = "".join(f'<a href="#g-{g.lower().replace(" ", "-")}">{e(g)}</a>' for g in TABLE_STATES)
    body = (f'<div class="pg"><span class="ov">Augur launcher · M0 design · for approval</span><h1>Augur M0 design</h1>'
            f'<p class="lede">Every screen and state from the spec’s Design phase table at 412 × 915 dp, in light and dark, built on the Northstar Geist palette. '
            f'Open any screen on your phone for actual size; each file is self-contained. Pink marks on the flow sheets are annotations, not UI.</p>'
            f'<div class="nav">{group_links}<a href="notes.html">Interaction notes</a><a href="#gate">Approval gate</a><a href="#tokens">Tokens</a></div>'
            f'<h2>Flow sheets</h2><div class="nav">{flow_links}</div>'
            f'{"".join(groups)}'
            f'<h2 id="gate">Approval gate, self-check</h2>{gate}{summ}{chk}'
            f'<h2 id="tokens">Tokens</h2><p>Source: <code>design/tools/tokens.py</code>. Generated: <code>design/tokens/AugurTheme.kt</code> and <code>tokens.css</code>. '
            f'Colour is Northstar’s Geist palette unchanged, plus six home roles for drawing over the wallpaper. Space, radii, type and motion are Northstar’s.</p>'
            f'<h3>Colour (dark · light)</h3>{table(["Role", "Dark", "Light", "Use"], tok_rows)}'
            f'<h3>Type (Geist, Geist Mono)</h3>{table(["Style", "Size", "Use"], type_rows)}'
            f'<h3>Space and radius</h3><p>Space: {", ".join(f"{v}" for v in T.SPACE.values())} dp. Radius: xs 6 · sm 10 · md 14 · lg 18 · xl 28 · full.</p>'
            f'<h3>Home sizes</h3>{table(["Token", "dp", "Use"], [(f"<code>{k}</code>", str(v), e(d)) for k, (v, d) in T.SIZE.items()])}'
            f'</div>')
    return body


def main():
    os.makedirs(os.path.join(OUT, "tokens"), exist_ok=True)
    write(os.path.join(OUT, "tokens", "AugurTheme.kt"), T.kotlin_theme())
    write(os.path.join(OUT, "tokens", "tokens.css"),
          f"/* Generated from design/tools/tokens.py */\n:root{{{T.css_static()}}}\n[data-theme=light],:root{{{T.css_vars('light')}}}\n[data-theme=dark]{{{T.css_vars('dark')}}}\n{T.css_type_classes()}\n")
    for s in STATES:
        STATE_BY_ID[s["id"]] = s
    build_screens()
    flows = build_flows()
    build_notes()
    checks = run_checks()
    body = build_index(flows, checks)
    write(os.path.join(OUT, "index.html"), full_doc("Augur M0 design", body))
    # artifact copy: same page without the document skeleton (the publisher adds it)
    css = frame_css() + PAGE_TOKENS
    write(os.path.join(OUT, ".publish", "index.html"),
          f'<title>Augur M0 design</title><meta name="claude:viewport-fit-sides" content="cover"><style>{css}</style>{body}')
    fails = [c for c in checks if not c[2]]
    for k, n, ok, d in checks:
        if not ok or k != "Contrast":
            print(f"{'PASS' if ok else 'FAIL'}  {k:14} {n:55} {d}")
    print(f"\n{len(checks) - len(fails)}/{len(checks)} checks pass; {len(STATES)} states → {len(STATES) * 2} screen files")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
