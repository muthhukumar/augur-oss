"""Placeholder apps and glyphs for the M0 screens. Generic names and simple line glyphs (Lucide-style,
24-unit grid, 1.9 stroke); no real brand names or logos."""

G = {
    "mail": '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="m3 7 9 6 9-6"/>',
    "news": '<path d="M4 5h13v14H6a2 2 0 0 1-2-2z"/><path d="M17 9h3v8a2 2 0 0 1-2 2"/><path d="M8 9h5M8 13h5M8 16h3"/>',
    "activity": '<path d="M3 12h4l3-8 4 16 3-8h4"/>',
    "bus": '<rect x="5" y="3" width="14" height="15" rx="3"/><path d="M5 11h14M8 21v-3M16 21v-3"/><path d="M8.5 14.5h.01M15.5 14.5h.01"/>',
    "hash": '<path d="M5 9h15M4 15h15M10 3 8 21M16 3l-2 18"/>',
    "doc": '<path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"/><path d="M14 3v5h5M9 13h6M9 17h6"/>',
    "calendar": '<rect x="3" y="5" width="18" height="16" rx="2"/><path d="M3 10h18M8 3v4M16 3v4"/>',
    "bubble": '<path d="M21 12a8.5 8.5 0 0 1-12.6 7.4L3 21l1.6-5.4A8.5 8.5 0 1 1 21 12z"/>',
    "mic": '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3"/>',
    "music": '<path d="M9 18V5l12-2v13"/><circle cx="6" cy="18" r="3"/><circle cx="18" cy="16" r="3"/>',
    "pin": '<path d="M20 10c0 6-8 12-8 12s-8-6-8-12a8 8 0 0 1 16 0z"/><circle cx="12" cy="10" r="3"/>',
    "headphones": '<path d="M3 18v-6a9 9 0 0 1 18 0v6"/><path d="M21 19a2 2 0 0 1-2 2h-1v-6h3zM3 19a2 2 0 0 0 2 2h1v-6H3z"/>',
    "book": '<path d="M2 4h6a4 4 0 0 1 4 4v13a3 3 0 0 0-3-3H2zM22 4h-6a4 4 0 0 0-4 4v13a3 3 0 0 1 3-3h7z"/>',
    "alarm": '<circle cx="12" cy="13" r="8"/><path d="M12 9v4l2 2M5 3 2 6M22 6l-3-3"/>',
    "play": '<rect x="2" y="4" width="20" height="16" rx="3"/><path d="m10 9 5 3-5 3z"/>',
    "pencil": '<path d="M12 20h9"/><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4z"/>',
    "check": '<rect x="3" y="3" width="18" height="18" rx="3"/><path d="m8 12 3 3 5-6"/>',
    "languages": '<path d="M4 5h8M8 3v2M5 13c3-2 5-5 5.5-8M6 9c1.5 2.5 3.5 4 6 5"/><path d="m12 21 4.5-10 4.5 10M13.5 18h6"/>',
    "train": '<rect x="5" y="3" width="14" height="14" rx="3"/><path d="M5 10h14M8 21l2-4M16 21l-2-4"/>',
    "wallet": '<path d="M19 7V5a2 2 0 0 0-2-2H5a2 2 0 0 0 0 4h15a1 1 0 0 1 1 1v4h-4a2 2 0 0 0 0 4h4v4a1 1 0 0 1-1 1H5a2 2 0 0 1-2-2V5"/>',
    "bank": '<path d="M3 21h18M5 21V10M10 21V10M14 21V10M19 21V10M2 10l10-7 10 7z"/>',
    "cloudsun": '<path d="M12 2v2M4.9 4.9l1.4 1.4M2 12h2M19.1 4.9l-1.4 1.4"/><path d="M8 12a4 4 0 0 1 7.6-1.7"/><path d="M17.5 21H9a5 5 0 1 1 4.6-7h.9a3.5 3.5 0 0 1 3 7z"/>',
    "flame": '<path d="M12 22c4 0 7-3 7-7 0-5-5-7-5-12-3 2-4 5-3.5 8C9 10 8 8.5 8 7c-2 2-3 5-3 8 0 4 3 7 7 7z"/>',
    "clapper": '<rect x="3" y="9" width="18" height="12" rx="2"/><path d="m3 9 1.5-5 16 3.5-.5 1.5M8.5 5l2 4M14 6l2 3"/>',
    "forum": '<path d="M14 9a2 2 0 0 1-2 2H6l-3 3V4a2 2 0 0 1 2-2h7a2 2 0 0 1 2 2z"/><path d="M18 9h1a2 2 0 0 1 2 2v10l-3-3h-6a2 2 0 0 1-2-2v-1"/>',
    "puzzle": '<path d="M4 8h4a2 2 0 1 1 4 0h4v4a2 2 0 1 1 0 4v4H4z"/>',
    "phone": '<path d="M22 16.9v3a2 2 0 0 1-2.2 2 19.8 19.8 0 0 1-8.6-3.1 19.5 19.5 0 0 1-6-6A19.8 19.8 0 0 1 2.1 4.2 2 2 0 0 1 4.1 2h3a2 2 0 0 1 2 1.7c.1.9.4 1.8.7 2.7a2 2 0 0 1-.5 2.1L8 9.8a16 16 0 0 0 6 6l1.3-1.3a2 2 0 0 1 2.1-.4c.9.3 1.8.6 2.7.7a2 2 0 0 1 1.7 2z"/>',
    "message": '<path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/>',
    "compass": '<circle cx="12" cy="12" r="9"/><path d="m16 8-2 6-6 2 2-6z"/>',
    "camera": '<path d="M14.5 4h-5L7.5 7H4a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2h-3.5z"/><circle cx="12" cy="13" r="3.5"/>',
    "image": '<rect x="3" y="3" width="18" height="18" rx="2"/><circle cx="9" cy="9" r="2"/><path d="m21 15-5-5L5 21"/>',
    "folder": '<path d="M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-8l-2-3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2z"/>',
    "gear": '<path d="M12.2 2h-.4a2 2 0 0 0-2 2v.2a2 2 0 0 1-1 1.7l-.4.2a2 2 0 0 1-2 0l-.2-.1a2 2 0 0 0-2.7.7l-.2.4a2 2 0 0 0 .7 2.7l.2.1a2 2 0 0 1 1 1.7v.5a2 2 0 0 1-1 1.7l-.2.1a2 2 0 0 0-.7 2.7l.2.4a2 2 0 0 0 2.7.7l.2-.1a2 2 0 0 1 2 0l.4.2a2 2 0 0 1 1 1.7v.2a2 2 0 0 0 2 2h.4a2 2 0 0 0 2-2v-.2a2 2 0 0 1 1-1.7l.4-.2a2 2 0 0 1 2 0l.2.1a2 2 0 0 0 2.7-.7l.2-.4a2 2 0 0 0-.7-2.7l-.2-.1a2 2 0 0 1-1-1.7v-.5a2 2 0 0 1 1-1.7l.2-.1a2 2 0 0 0 .7-2.7l-.2-.4a2 2 0 0 0-2.7-.7l-.2.1a2 2 0 0 1-2 0l-.4-.2a2 2 0 0 1-1-1.7V4a2 2 0 0 0-2-2z"/><circle cx="12" cy="12" r="3"/>',
    "calculator": '<rect x="5" y="2" width="14" height="20" rx="2"/><path d="M8 6h8M8 11h.01M12 11h.01M16 11h.01M8 15h.01M12 15h.01M16 15h.01M8 19h.01M12 19h.01M16 19h.01"/>',
    "video": '<rect x="2" y="6" width="14" height="12" rx="2"/><path d="m16 10 6-4v12l-6-4"/>',
    "bag": '<path d="M6 2 3 6v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6l-3-4zM3 6h18M16 10a4 4 0 0 1-8 0"/>',
    "star": '<path d="m12 3 2.6 5.6 6.1.7-4.5 4.2 1.2 6L12 16.6l-5.4 2.9 1.2-6-4.5-4.2 6.1-.7z"/>',
    "leaf": '<path d="M11 20A7 7 0 0 1 9.8 6.1C15.5 5 17 4.5 19 2c1 2 2 4.2 2 8 0 5.5-4.8 10-10 10z"/><path d="M2 21c0-3 1.9-5.4 5.1-6"/>',
    "car": '<path d="M5 17h14v-5l-2-5H7l-2 5z"/><path d="M5 12h14"/><circle cx="8" cy="17" r="2"/><circle cx="16" cy="17" r="2"/>',
    "utensils": '<path d="M3 2v7c0 1.1.9 2 2 2h4a2 2 0 0 0 2-2V2M7 2v20M21 15V2a5 5 0 0 0-5 5v6c0 1.1.9 2 2 2h3zm0 0v7"/>',
    "scan": '<path d="M3 7V5a2 2 0 0 1 2-2h2M17 3h2a2 2 0 0 1 2 2v2M21 17v2a2 2 0 0 1-2 2h-2M7 21H5a2 2 0 0 1-2-2v-2M7 12h10"/>',
    "user": '<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>',
    "dumbbell": '<path d="M6.5 6.5v11M17.5 6.5v11M3 9.5v5M21 9.5v5M6.5 12h11"/>',
    "plane": '<path d="M17.8 19.2 16 11l3.5-3.5C21 6 21.5 4 21 3c-1-.5-3 0-4.5 1.5L13 8 4.8 6.2c-.5-.1-.9.1-1.1.5l-.3.5c-.2.5-.1 1 .3 1.3L9 12l-2 3H4l-1 1 3 2 2 3 1-1v-3l3-2 3.5 5.3c.3.4.8.5 1.3.3l.5-.2c.4-.3.6-.7.5-1.2z"/>',
    "home": '<path d="M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"/>',
    # UI glyphs
    "search": '<circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/>',
    "x": '<path d="M18 6 6 18M6 6l12 12"/>',
    "chev-r": '<path d="m9 18 6-6-6-6"/>',
    "chev-l": '<path d="m15 18-6-6 6-6"/>',
    "chev-d": '<path d="m6 9 6 6 6-6"/>',
    "info": '<circle cx="12" cy="12" r="9"/><path d="M12 16v-4M12 8h.01"/>',
    "pushpin": '<path d="M12 17v5M9 10.8a2 2 0 0 1-1.1 1.8l-1.8.9A2 2 0 0 0 5 15.2V17h14v-1.8a2 2 0 0 0-1.1-1.8l-1.8-.9a2 2 0 0 1-1.1-1.8V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z"/>',
    "eye-off": '<path d="M10.7 5.1A10.7 10.7 0 0 1 22 12a14 14 0 0 1-2.4 3.4M14.1 14.2a3 3 0 0 1-4.2-4.2M17.5 17.5A10.7 10.7 0 0 1 2 12a14 14 0 0 1 4.4-5.5M2 2l20 20"/>',
    "pin-off": '<path d="M12.75 7.09a3 3 0 0 1 2.16 2.16M17.07 12.1A8 8 0 0 0 20 10a8 8 0 0 0-11.9-7M5.5 5.5A8 8 0 0 0 4 10c0 6 8 12 8 12a30 30 0 0 0 3.8-3.2M2 2l20 20"/>',
    "dock": '<rect x="3" y="3" width="18" height="18" rx="3"/><path d="M3 15h18M8 18h.01M12 18h.01M16 18h.01"/>',
    "app-info": '<rect x="3" y="3" width="18" height="18" rx="4"/><path d="M12 16v-5M12 8h.01"/>',
    "plus": '<path d="M12 5v14M5 12h14"/>',
    "trash": '<path d="M3 6h18M8 6V4h8v2M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6"/>',
    "focus": '<circle cx="12" cy="12" r="3"/><path d="M3 7V5a2 2 0 0 1 2-2h2M17 3h2a2 2 0 0 1 2 2v2M21 17v2a2 2 0 0 1-2 2h-2M7 21H5a2 2 0 0 1-2-2v-2"/>',
    "wifi": '<path d="M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0M2 9a15 15 0 0 1 20 0M12 20h.01"/>',
    "moon": '<path d="M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9z"/>',
    "building": '<rect x="4" y="2" width="16" height="20" rx="2"/><path d="M9 22v-4h6v4M8 6h.01M16 6h.01M12 6h.01M12 10h.01M12 14h.01M16 10h.01M16 14h.01M8 10h.01M8 14h.01"/>',
    "alert": '<path d="m21.7 18-8-14a2 2 0 0 0-3.4 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.7-3z"/><path d="M12 9v4M12 17h.01"/>',
    "shield": '<path d="M20 13c0 5-3.5 7.5-7.7 9a1 1 0 0 1-.7 0C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.2-2.7a1.2 1.2 0 0 1 1.6 0C14.5 3.8 17 5 19 5a1 1 0 0 1 1 1z"/>',
    "lock": '<rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>',
    "bars": '<path d="M3 20h18M6 16v-4M10 16V8M14 16v-6M18 16V4"/>',
    "share": '<path d="M4 12v8a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-8M16 6l-4-4-4 4M12 2v13"/>',
    "clock": '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
    "walk": '<circle cx="13" cy="4" r="2"/><path d="m9 20 3-6 3 3v4M6 12l3-4 4-1 2 4 3 1M12 14l-1-4"/>',
    "battery": '<rect x="2" y="7" width="17" height="10" rx="2"/><path d="M22 11v2M6 10v4M10 10v4"/>',
    "bolt": '<path d="M13 2 4 14h7l-1 8 9-12h-7z"/>',
    "flask": '<path d="M10 2v7.5L4.5 19A2 2 0 0 0 6.3 22h11.4a2 2 0 0 0 1.8-3L14 9.5V2M8.5 2h7M7 16h10"/>',
    "database": '<ellipse cx="12" cy="5" rx="9" ry="3"/><path d="M3 5v14c0 1.7 4 3 9 3s9-1.3 9-3V5M3 12c0 1.7 4 3 9 3s9-1.3 9-3"/>',
    "sparkle": '<path d="M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5 18 18M6 18l2.5-2.5M15.5 8.5 18 6"/>',
    "grip": '<path d="M9 6h.01M15 6h.01M9 12h.01M15 12h.01M9 18h.01M15 18h.01"/>',
    "arrow-r": '<path d="M5 12h14M13 6l6 6-6 6"/>',
    "skip-b": '<path d="M3 12a9 9 0 1 0 3-6.7L3 8"/><path d="M3 3v5h5"/>',
    "skip-f": '<path d="M21 12a9 9 0 1 1-3-6.7L21 8"/><path d="M21 3v5h-5"/>',
    "pause": '<rect x="6" y="4" width="4" height="16" rx="1"/><rect x="14" y="4" width="4" height="16" rx="1"/>',
    "augur": '<circle cx="12" cy="12" r="9"/><path d="M3.5 15.5h17"/><path d="M12 6.5v1.6M12 10.9v1.6M9.6 9.5h1.6M12.8 9.5h1.6"/>',
    "radio": '<circle cx="12" cy="12" r="2"/><path d="M16.2 7.8a6 6 0 0 1 0 8.4M7.8 16.2a6 6 0 0 1 0-8.4M19.1 4.9a10 10 0 0 1 0 14.2M4.9 19.1a10 10 0 0 1 0-14.2"/>',
    "send": '<path d="M22 2 11 13M22 2l-7 20-4-9-9-4z"/>',
    "nav": '<path d="m3 11 19-9-9 19-2-8z"/>',
    "keyboard": '<rect x="2" y="5" width="20" height="14" rx="2"/><path d="M6 9h.01M10 9h.01M14 9h.01M18 9h.01M7 15h10"/>',
    # Launcher step 4: tiles.
    "flashlight": '<path d="M7 2h10v4l-3 4v11a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V10L7 6z"/><path d="M7 6h10M12 13v2"/>',
    "bluetooth": '<path d="m7 7 10 10-5 5V2l5 5L7 17"/>',
    "rotate": '<path d="M21 12a9 9 0 1 1-3-6.7L21 8"/><path d="M21 3v5h-5"/>',
    "sun": '<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>',
    "globe": '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18"/>',
    "timer": '<circle cx="12" cy="14" r="8"/><path d="M10 2h4M12 14l3-3"/>',
    "dnd": '<circle cx="12" cy="12" r="9"/><path d="M8 12h8"/>',
}

# key: (label, colour, glyph, distracting)
APPS = {
    "audiobooks": ("Audiobooks", "#C2410C", "headphones", False),
    "bank": ("Bank", "#166534", "bank", False),
    "browser": ("Browser", "#1D4ED8", "compass", False),
    "calculator": ("Calculator", "#3F3F46", "calculator", False),
    "calendar": ("Calendar", "#2563EB", "calendar", False),
    "camera": ("Camera", "#27272A", "camera", False),
    "chat": ("Chat", "#16A34A", "bubble", False),
    "clips": ("Clips", "#DB2777", "clapper", True),
    "clock": ("Clock", "#4338CA", "alarm", False),
    "sleep": ("Sleep Timer", "#312E81", "moon", False),
    "contacts": ("Contacts", "#0E7490", "user", False),
    "docs": ("Docs", "#1E40AF", "doc", False),
    "feed": ("Feed", "#EA580C", "flame", True),
    "files": ("Files", "#0369A1", "folder", False),
    "fit": ("Fit", "#BE123C", "activity", False),
    "flights": ("Flights", "#0284C7", "plane", False),
    "food": ("Food", "#B45309", "utensils", False),
    "forum": ("Forum", "#C2410C", "forum", True),
    "gym": ("Gym Log", "#52525B", "dumbbell", False),
    "mail": ("Mail", "#DC2626", "mail", False),
    "maps": ("Maps", "#059669", "pin", False),
    "meditate": ("Meditate", "#0D9488", "leaf", False),
    "meet": ("Meet", "#047857", "video", False),
    "messages": ("Messages", "#2563EB", "message", False),
    "music": ("Music", "#9333EA", "music", False),
    "news": ("Daily News", "#18181B", "news", False),
    "notes": ("Notes", "#CA8A04", "pencil", False),
    "phone": ("Phone", "#15803D", "phone", False),
    "photos": ("Photos", "#E11D48", "image", False),
    "podcasts": ("Podcasts", "#7C3AED", "mic", False),
    "puzzle": ("Puzzle", "#65A30D", "puzzle", True),
    "radio": ("Radio", "#9F1239", "radio", False),
    "reader": ("Reader", "#78350F", "book", False),
    "ride": ("Ride", "#111827", "car", False),
    "scanner": ("Scanner", "#475569", "scan", False),
    "settings": ("Settings", "#52525B", "gear", False),
    "shop": ("Shop", "#EA580C", "bag", False),
    "skymap": ("Sky Map", "#1E1B4B", "star", False),
    "tasks": ("Tasks", "#0F766E", "check", False),
    "teamchat": ("Team Chat", "#6D28D9", "hash", False),
    "train": ("Train Times", "#B91C1C", "train", False),
    "translate": ("Translate", "#2563EB", "languages", False),
    "transit": ("Transit", "#0F766E", "bus", False),
    "video": ("Video", "#DC2626", "play", True),
    "wallet": ("Wallet", "#1F2937", "wallet", False),
    "weather": ("Weather", "#0EA5E9", "cloudsun", False),
}

DOCK = ["phone", "messages", "browser", "camera", "photos"]


def glyph(name, size=20, stroke="currentColor", width=1.9, extra=""):
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{stroke}" stroke-width="{width}" '
            f'stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"{extra}>{G[name]}</svg>')


def app_icon(key, size=56, badge=None, initial=None, color=None, glyph_=None):
    """Circular adaptive-icon style. `badge` = app key drawn small at bottom-right (shortcut predictions).
    `initial` draws a contact avatar letter instead of the app glyph."""
    label, col, g, _ = APPS[key]
    col = color or col
    inner = (f'<span class="ini" style="font-size:{size * 0.42:.0f}px">{initial}</span>' if initial
             else glyph(glyph_ or g, round(size * 0.48), "#fff", 2.0))
    b = ""
    if badge:
        bs = max(18, round(size * 0.38))
        _, bcol, bg, _ = APPS[badge]
        b = (f'<span class="badge" style="width:{bs}px;height:{bs}px;background:{bcol}">{glyph(bg, round(bs * 0.56), "#fff", 2.4)}</span>')
    return (f'<span class="ic" style="width:{size}px;height:{size}px;--c:{col}">{inner}{b}</span>')


def label(key):
    return APPS[key][0]
