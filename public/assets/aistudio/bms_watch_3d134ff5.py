#!/usr/bin/env python3
"""
BookMyShow ticket watcher -> phone alerts via ntfy.sh.

Polls the movie's showtimes page, reads the JSON the page embeds
(window.__INITIAL_STATE__), and sends an alert every time something opens on a
watched venue/screen: a new show is listed, or a sold-out show gets seats back.

Run:  python bms_watch.py                  (normal)
      python bms_watch.py --once           (one poll, then exit)
      python bms_watch.py --dry-run        (print alerts instead of sending)
      python bms_watch.py --sample-alert   (send one example alert built from a real show)
      python bms_watch.py --test-file saved_page.html   (parse a saved page, no network)
See README.md.
"""

# ============================== CONFIG ======================================
NTFY_SERVER = "https://ntfy.sh"
NTFY_TOPIC = "CHANGE-ME-to-your-own-topic"   # REQUIRED: your own long random topic (see README). Anyone who knows it can read it.

MOVIE_NAME = "Avengers: Doomsday"
CITY = "Hyderabad"
CITY_SLUG = "hyderabad"         # as in BookMyShow URLs (used for seat-map links)
DATE_CODE = "20261217"            # YYYYMMDD
DATE_LABEL = "17 Dec 2026"

# REQUIRED: open the movie on BookMyShow, pick your city and date, copy the link from
# the browser address bar and paste it here.
PRIMARY_URL = "PASTE-YOUR-BOOKMYSHOW-MOVIE-LINK-HERE"

# One entry per venue/screen. Matching is case-insensitive and fuzzy.
#   venue_code      exact BookMyShow venue code (most reliable); "" to skip
#   venue_names     fuzzy-matched against the venue name if the code doesn't match
#   screen_keywords any one of these, fuzzy-matched against the show's screen
#                   label (e.g. "LASER 4K ATMOS") plus its format heading
#                   (e.g. "English MS INFVSN 2D")
#   screen_names    the auditorium's fixed name on the venue page (e.g. "SCREEN 1").
#                   Catches shows on that screen even when the label is only a
#                   format name. Looked up on the venue page when a new show appears.
#   (no screen_keywords and no screen_names = every screen at the venue)
#   venue_url       the venue's page: used for the "Book now" button, the screen
#                   lookup, and the screen name / seat prices in the alert
TARGETS = [
    {
        "label": "Prasads PCX HDR by Barco",
        "venue_code": "PRHN",
        "venue_names": ["Prasads Multiplex"],
        # BookMyShow, Dec 2026: SCREEN 4, label "PCX HDR by BARCO", format "HDR By Barco".
        "screen_keywords": ["HDR by Barco"],
        "screen_names": ["SCREEN 4"],
        "venue_url": "",  # optional: paste the cinema's BookMyShow page link
    },
    {
        "label": "Prasads PCX Screen",
        "venue_code": "PRHN",
        "venue_names": ["Prasads Multiplex"],
        # BookMyShow, Dec 2026: SCREEN 6, label "PCX Screen" (the big ex-IMAX screen).
        "screen_keywords": ["PCX Screen"],
        "screen_names": ["SCREEN 6"],
        "venue_url": "",  # optional: paste the cinema's BookMyShow page link
    },
    {
        "label": "Allu Dolby Cinema",
        "venue_code": "ALUC",
        "venue_names": ["Allu Cinemas Kokapet", "Allu Cinemas"],
        # BookMyShow, Dec 2026: SCREEN 1, label "DOLBY CINEMA", format "DOLBY CINEMA 2D/3D" or "2D".
        # Screens 2-4 are "LASER 4K ATMOS". Plain "Dolby" would also match labels
        # like "4K DOLBY ATMOS", so the keyword is the full "Dolby Cinema".
        "screen_keywords": ["Dolby Cinema"],
        "screen_names": ["SCREEN 1"],
        "venue_url": "",  # optional: paste the cinema's BookMyShow page link
    },
]

FUZZY_THRESHOLD = 0.85        # 1.0 = exact words only; lower = looser
ALERT_NEW_SHOWS = True        # alert when a new show is listed on a watched screen
ALERT_SEATS_REOPEN = True     # alert when a sold-out show on a watched screen gets seats back
STARTUP_SUMMARY = True       # on every start, send one alert listing the current showtimes at the watched cinemas
STOP_AFTER_FIRST_ALERTS = False   # True: exit once every target has alerted at least once
MAX_SEPARATE_ALERTS = 3       # more events than this at one screen in one poll -> one combined alert
ENRICH_FROM_VENUE_PAGE = True # fetch the venue page when something opens (screen name, seat prices)
SCREEN_LOOKUP_RETRY = 300     # seconds before re-checking the venue page for shows it didn't list yet

ALERT_ICON_URL = "https://assets-in.bmscdn.com/m6/images/icons/new-logo-180.png"  # BookMyShow logo
ATTACH_ICON = False           # True: also attach the logo as an image (iPhone must download it first, which delays alerts)

POLL_SECONDS = 30
JITTER_SECONDS = 5            # random +/- added to each wait
MIN_POLL_SECONDS = 30         # hard floor, never poll faster than this
REQUEST_TIMEOUT = 20          # seconds, every request
HEARTBEAT_SECONDS = 600
BLOCK_BACKOFF_START = 120     # seconds, doubles on each consecutive block
BLOCK_BACKOFF_MAX = 1800
ERROR_BACKOFF_MAX = 300       # cap for ordinary network/parse errors
PARSE_FAIL_ALERT_AFTER = 20   # consecutive unreadable pages before one "page changed?" alert

KEEP_PC_AWAKE = True          # Windows: stop the PC idle-sleeping while this runs (screen may still turn off)
STATE_FILE = "bms_watch_state.json"   # remembers what was already alerted across restarts
USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)
# ============================ END CONFIG ====================================

import argparse
import datetime
import difflib
import json
import logging
import os
import random
import re
import sys
import time

import requests

log = logging.getLogger("bms_watch")
poll_log = logging.getLogger("bms_watch.poll")   # one "HH:MM:SS | 200 | 1781KB | OK" line per poll

STATE_MARKER = "window.__INITIAL_STATE__"
# Checked only when the page has no embedded data: Cloudflare's passive
# "challenge-platform" script is on every normal page too.
CHALLENGE_MARKERS = (
    "just a moment", "cf-chl", "attention required", "captcha", "challenge-platform",
    "are you a robot", "access denied", "request unsuccessful", "px-captcha",
    "verify you are human",
)
AVAIL_TEXT = {"0": "Sold out", "1": "Filling fast", "2": "Filling fast", "3": "Available"}
AVAIL_DOT = {"0": "⚫", "1": "🟡", "2": "🟡", "3": "🟢"}   # BookMyShow's grey / yellow / green pills


def avail_label(code):
    """e.g. '🟡 Filling fast' -- the colour BookMyShow shows on the time pill."""
    return f"{AVAIL_DOT.get(code, '❔')} {AVAIL_TEXT.get(code, 'status ' + str(code))}"
_DRY_RUN = False


class Blocked(Exception):
    def __init__(self, msg, response=None):
        super().__init__(msg)
        self.response = response


class PageError(Exception):
    def __init__(self, msg, response=None):
        super().__init__(msg)
        self.response = response


# ----------------------------------------------------------------- matching

def norm(s):
    return " ".join(re.sub(r"[^a-z0-9]+", " ", str(s or "").lower()).split())


def fuzzy_contains(needle, haystack, threshold=FUZZY_THRESHOLD):
    """True if `needle` appears in `haystack`, allowing small spelling/spacing differences."""
    n, h = norm(needle), norm(haystack)
    if not n or not h:
        return False
    if n in h or n.replace(" ", "") in h.replace(" ", ""):
        return True
    nt, ht = n.split(), h.split()
    # words with digits ("2d", "3d", "4k", "70mm") must match exactly: 2D is not 3D
    digit_words = {t for t in nt if any(ch.isdigit() for ch in t)}
    for size in {len(nt) - 1, len(nt), len(nt) + 1}:
        if size < 1:
            continue
        for i in range(0, max(1, len(ht) - size + 1)):
            words = ht[i:i + size]
            if not digit_words <= set(words):
                continue
            if difflib.SequenceMatcher(None, n, " ".join(words)).ratio() >= threshold:
                return True
    return False


def venue_matches(target, venue):
    if target.get("venue_code") and target["venue_code"].upper() == (venue["code"] or "").upper():
        return True
    return any(fuzzy_contains(name, venue["name"]) for name in target.get("venue_names", []))


def screen_matches(target, show, screen_name=""):
    """Is `show` on the target's screen? `screen_name` is the venue page's name for it, if known."""
    keywords = target.get("screen_keywords") or []
    names = target.get("screen_names") or []
    if not keywords and not names:
        return True
    text = f"{show['screen'] or ''} {show['section'] or ''}"
    if any(fuzzy_contains(k, text) for k in keywords):
        return True
    return bool(screen_name) and any(norm(n) == norm(screen_name) for n in names)


# ------------------------------------------------------------------ parsing

def extract_state(html):
    i = html.find(STATE_MARKER)
    if i < 0:
        raise PageError("no __INITIAL_STATE__ in page")
    j = html.find("=", i) + 1
    while html[j].isspace():
        j += 1
    try:
        obj, _ = json.JSONDecoder().raw_decode(html, j)
    except ValueError as e:
        raise PageError(f"could not decode page JSON: {e}") from e
    return obj


def walk(obj):
    """Yield every dict inside obj."""
    stack = [obj]
    while stack:
        o = stack.pop()
        if isinstance(o, dict):
            yield o
            stack.extend(o.values())
        elif isinstance(o, list):
            stack.extend(o)


def section_title(section):
    parts = []
    for t in section.get("text") or []:
        for c in (t or {}).get("components") or []:
            if c.get("text"):
                parts.append(c["text"])
    return " ".join(parts)


def parse_showtimes(html, date_code=DATE_CODE):
    """Return a dict describing the movie page for `date_code`. Raises PageError if unreadable."""
    state = extract_state(html)
    queries = (state.get("showtimesFunctionalApi") or {}).get("queries") or {}
    if not queries:
        raise PageError("showtimesFunctionalApi.queries missing")

    dyn = [q for k, q in queries.items() if k.startswith("fetchPrimaryDynamic")]
    if not dyn:
        raise PageError("no fetchPrimaryDynamic query in page")
    same_date = [q for q in dyn if str((q.get("originalArgs") or {}).get("dateCode")) == date_code]
    query = (same_date or dyn)[0]
    if query.get("status") != "fulfilled":
        raise PageError(f"showtimes query status is {query.get('status')!r}")
    data = (query.get("data") or {}).get("data")
    if not isinstance(data, dict):
        raise PageError("showtimes query has no data")

    page_date = str((data.get("additionalData") or {}).get("dateCode") or "")
    strip_dates = []
    for d in walk(data.get("topStickyWidgets") or []):
        cta = d.get("cta") or {}
        if cta.get("type") == "dateSelector" and d.get("id"):
            strip_dates.append(str(d["id"]))
    strip_dates.sort()

    venues = []
    for card in walk(data.get("showtimeWidgets") or []):
        if card.get("type") != "venue-card":
            continue
        ad = card.get("additionalData") or {}
        venue = {"code": ad.get("venueCode"), "name": ad.get("venueName") or "", "url": None, "shows": []}
        for d in walk(card.get("header") or {}):
            url = (d.get("additionalData") or {}).get("redirectionUrl")
            if url:
                venue["url"] = url
                break
        for sec in card.get("showtimesSections") or []:
            title = section_title(sec)
            sec_event = str((sec.get("additionalData") or {}).get("eventCode") or "")
            for st in sec.get("showtimes") or []:
                sad = st.get("additionalData") or {}
                venue["shows"].append({
                    "time": st.get("title") or sad.get("showTime"),
                    "time_code": str(sad.get("showTimeCode") or ""),
                    "screen": st.get("screenAttr") or sad.get("attributes"),
                    "section": title,
                    "date": str(sad.get("showDateCode") or ""),
                    "session": str(sad.get("sessionId") or ""),
                    "avail": str(sad.get("availStatus") or ""),
                    "event": sec_event,      # format-specific event code, e.g. ET00526306
                })
        venue["shows"].sort(key=lambda s: s["time_code"] or s["time"] or "")
        venues.append(venue)

    shows_on_date = sum(1 for v in venues for s in v["shows"] if s["date"] == date_code)
    date_open = date_code in strip_dates and page_date == date_code and shows_on_date > 0
    return {"date_open": date_open, "page_date": page_date, "strip_dates": strip_dates,
            "venues": venues, "shows_on_date": shows_on_date}


def target_venue(parsed, target, date_code=DATE_CODE):
    """(venue, [its shows on date_code]) or (None, [])."""
    for v in parsed["venues"]:
        if venue_matches(target, v):
            return v, [s for s in v["shows"] if s["date"] == date_code]
    return None, []


def find_matches(parsed, targets=TARGETS, date_code=DATE_CODE, screens=None):
    """{target label: (venue, [shows on the target screen])} for targets with at least one.

    `screens` maps session id -> venue-page screen name (e.g. "SCREEN 1")."""
    screens = screens or {}
    out = {}
    for t in targets:
        venue, shows = target_venue(parsed, t, date_code)
        hits = [s for s in shows if screen_matches(t, s, screens.get(s["session"], ""))]
        if hits:
            out[t["label"]] = (venue, hits)
    return out


def venue_details(session, target, date_code=DATE_CODE):
    """Best effort: {session id or show time: {screen_name, attributes, categories}} from the venue page.

    Venue pages list Event[] -> ChildEvents[] -> ShowTimes[], each show carrying
    "ScreenName" (e.g. "SCREEN 4"), "Attributes" (e.g. "PCX HDR by BARCO") and
    Categories[] with seat class, price and availability.
    """
    url = target.get("venue_url")
    if not url or not ENRICH_FROM_VENUE_PAGE:
        return {}
    try:
        state = extract_state(fetch(session, url).text)
    except Exception as e:  # never let this block an alert
        log.warning("venue page check failed for %s: %s", target["label"], e)
        return {}
    out = {}
    for ev in walk(state):
        if "EventTitle" not in ev or not fuzzy_contains(MOVIE_NAME, ev.get("EventTitle")):
            continue
        for child in ev.get("ChildEvents") or []:
            for sh in child.get("ShowTimes") or []:
                if not str(sh.get("ShowDateTime") or "").startswith(date_code):
                    continue
                info = {
                    "screen_name": (sh.get("ScreenName") or "").strip(),
                    "attributes": (sh.get("Attributes") or "").strip(),
                    "categories": [
                        (c.get("PriceDesc") or "?", c.get("CurPrice") or "", str(c.get("AvailStatus") or ""))
                        for c in sh.get("Categories") or []
                    ],
                }
                if sh.get("SessionId"):
                    out[str(sh["SessionId"])] = info
                if sh.get("ShowTime"):
                    out.setdefault("time:" + norm(sh["ShowTime"]), info)
    return out


# ------------------------------------------------------------------ network

def make_session():
    s = requests.Session()
    s.headers.update({
        "User-Agent": USER_AGENT,
        "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language": "en-IN,en;q=0.9",
    })
    return s


def classify(r):
    """What a response looks like: OK, BLOCKED, CHALLENGE, CHALLENGE (empty), NO DATA or HTTP <code>."""
    text = r.text if r.content else ""
    has_data = STATE_MARKER in text
    if r.headers.get("cf-mitigated", "").lower() == "challenge":
        return "CHALLENGE"
    if not has_data and any(m in text[:200000].lower() for m in CHALLENGE_MARKERS):
        return "CHALLENGE"
    if "cf-ray" in r.headers and not text.strip():
        return "CHALLENGE (empty)"
    if r.status_code in (403, 429):
        return "BLOCKED"
    if r.status_code != 200:
        return f"HTTP {r.status_code}"
    return "OK" if has_data else "NO DATA"


def fetch(session, url):
    r = session.get(url, timeout=REQUEST_TIMEOUT)
    r.verdict = classify(r)
    if r.verdict.startswith(("CHALLENGE", "BLOCKED")):
        raise Blocked(f"HTTP {r.status_code}, {r.verdict.lower()}", r)
    if r.verdict != "OK":
        raise PageError(f"HTTP {r.status_code}, {r.verdict.lower()}", r)
    return r


def status_key(r):
    """The status we watch for changes: the HTTP code, plus a challenge flag when there is one."""
    if r is None:
        return None
    v = getattr(r, "verdict", "")
    return f"{r.status_code} {v}" if v.startswith("CHALLENGE") else str(r.status_code)


def poll_line(r, note):
    if r is None:
        poll_log.info("ERR | - | %s", note)
    else:
        n = len(r.content)
        size = f"{round(n / 1024)}KB" if n >= 1024 else f"{n}B"
        poll_log.info("%s | %s | %s", r.status_code, size, note)


def notify(title, message, click=None, priority=4, tags=None, actions=None, dry_run=False):
    log.info("ALERT: %s | %s", title, message.replace("\n", " / "))
    if dry_run:
        return True
    payload = {"topic": NTFY_TOPIC, "title": title, "message": message, "priority": priority,
               "tags": tags or []}
    if click:
        payload["click"] = click
    if actions:
        payload["actions"] = actions[:3]
    if ALERT_ICON_URL:
        payload["icon"] = ALERT_ICON_URL          # Android shows this as the notification icon
        if ATTACH_ICON:
            payload["attach"] = ALERT_ICON_URL    # iPhone shows attachments as a thumbnail
            payload["filename"] = "bookmyshow.png"
    try:
        r = requests.post(NTFY_SERVER.rstrip("/") + "/", json=payload, timeout=REQUEST_TIMEOUT)
        if r.status_code != 200:
            log.error("ntfy returned HTTP %s: %s", r.status_code, r.text[:200])
            return False
        return True
    except requests.RequestException as e:
        log.error("ntfy send failed: %s", e)
        return False


# -------------------------------------------------------------------- state

def state_path():
    return os.path.join(os.path.dirname(os.path.abspath(__file__)), STATE_FILE)


def load_state():
    try:
        with open(state_path(), encoding="utf-8") as f:
            st = json.load(f)
        if st.get("date_code") == DATE_CODE:
            return {"alerted": set(st.get("alerted", [])), "status": dict(st.get("status", {})),
                    "screens": dict(st.get("screens", {}))}
    except (OSError, ValueError):
        pass
    return {"alerted": set(), "status": {}, "screens": {}}


def save_state(state):
    if _DRY_RUN:          # a dry run must not stop a later real run from alerting
        return
    try:
        with open(state_path(), "w", encoding="utf-8") as f:
            json.dump({"date_code": DATE_CODE, "alerted": sorted(state["alerted"]),
                       "status": state["status"], "screens": state.get("screens", {})}, f, indent=1)
    except OSError as e:
        log.warning("could not save state: %s", e)


# ------------------------------------------------------------------- alerts

def nice_date():
    try:
        return datetime.datetime.strptime(DATE_CODE, "%Y%m%d").strftime("%a, %d %b").replace(" 0", " ")
    except ValueError:
        return DATE_LABEL


def short_venue(name):
    return (name or "").split(":")[0].strip() or name


def show_info(details, show):
    return details.get(show["session"]) or details.get("time:" + norm(show["time"])) or {}


def screen_text(info, show):
    attrs = info.get("attributes") or show["screen"] or ""
    parts = [p for p in (info.get("screen_name"), attrs) if p]
    return " · ".join(parts) or show["section"] or "?"


def seats_text(info):
    cats = info.get("categories") or []
    if not cats:
        return ""
    bits = []
    for name, price, avail in cats:
        price = f" ₹{float(price):.0f}" if re.fullmatch(r"[\d.]+", price or "") else ""
        bits.append(f"{name.strip().title()}{price} ({AVAIL_TEXT.get(avail, '?').lower()})")
    return "; ".join(bits)


def seat_map_url(venue, show):
    """The show's seat-selection page (what tapping the time pill opens), or None if unknown."""
    parts = [show.get("event"), venue.get("code"), show.get("session"), show.get("date")]
    if not all(parts):
        return None
    return f"https://in.bookmyshow.com/movies/{CITY_SLUG}/seat-layout/" + "/".join(parts)


def links(target, venue, shows=()):
    """(tap link, buttons). Book now opens the exact seat map of a show that has seats."""
    venue_link = target.get("venue_url") or venue.get("url") or PRIMARY_URL
    seat_links = [(s["time"], seat_map_url(venue, s)) for s in shows if s.get("avail") != "0"]
    seat_links = [(t, u) for t, u in seat_links if u]
    if not seat_links:
        return venue_link, [
            {"action": "view", "label": "Book now", "url": venue_link, "clear": True},
            {"action": "view", "label": "All cinemas", "url": PRIMARY_URL},
        ]
    if len(seat_links) == 1:
        actions = [{"action": "view", "label": "Book now", "url": seat_links[0][1], "clear": True}]
    else:
        actions = [{"action": "view", "label": f"Book {t}", "url": u, "clear": True}
                   for t, u in seat_links[:2]]
    actions.append({"action": "view", "label": "Theatre", "url": venue_link})
    return seat_links[0][1], actions


def build_show_alert(target, venue, show, kind, info):
    """Title/message for one show, in the style: emoji-labelled lines."""
    dot = AVAIL_DOT.get(show["avail"], "")
    if kind == "reopen":
        headline = f"Seats open {dot}"
    elif show["avail"] == "0":
        headline = "New show (sold out)"
    else:
        headline = f"New show {dot}"
    icon = "🎬" if kind == "new" and show["avail"] == "0" else "🔥"
    title = f"⏰ {show['time']} · {icon} {headline} · {short_venue(venue['name'])}"
    lines = [
        f"⏰ Show Time: {show['time']}",
        f"📍 Theatre: {venue['name']}",
        f"🖥️ Screen: {screen_text(info, show)}",
        f"🎬 Movie: {MOVIE_NAME} ({show['section']})" if show["section"] else f"🎬 Movie: {MOVIE_NAME}",
        f"📅 Date: {nice_date()}",
        f"🎟️ Status: {avail_label(show['avail'])}",
    ]
    seats = seats_text(info)
    if seats:
        lines.append(f"💺 Seats: {seats}")
    return title, "\n".join(lines)


def build_group_alert(target, venue, events, details):
    n = len(events)
    open_times = [show["time"] for show, _ in events if show["avail"] != "0"]
    if open_times:
        title = (f"⏰ {', '.join(open_times)} · 🔥 Seats open in {len(open_times)} of {n} shows · "
                 f"{short_venue(venue['name'])}")
    else:
        title = f"🎬 {n} new shows (sold out) · {short_venue(venue['name'])}"
    first_info = show_info(details, events[0][0])
    lines = []
    for show, kind in events:
        tag = "seats back" if kind == "reopen" else "new"
        lines.append(f"⏰ {show['time']} · {avail_label(show['avail'])} ({tag})")
    lines += [
        f"📍 Theatre: {venue['name']}",
        f"🖥️ Screen: {screen_text(first_info, events[0][0])}",
        f"🎬 Movie: {MOVIE_NAME}",
        f"📅 Date: {nice_date()}",
    ]
    return title, "\n".join(lines)


def show_events(target, shows, state):
    """[(show, 'new'|'reopen')] for shows that just appeared or just got seats back."""
    events = []
    for s in shows:
        key = f"{target['label']}|{s['session'] or s['time']}"
        prev = state["status"].get(key)
        if prev is None:
            if ALERT_NEW_SHOWS:
                events.append((s, "new"))
        elif prev == "0" and s["avail"] not in ("0", ""):
            if ALERT_SEATS_REOPEN:
                events.append((s, "reopen"))
    return events


def remember(target, shows, state):
    for s in shows:
        state["status"][f"{target['label']}|{s['session'] or s['time']}"] = s["avail"]


_LOOKUP = {"tried": set(), "at": {}}


def lookup_screens(target, parsed, state, session):
    """Fill state["screens"] (session id -> screen name) from the venue page for shows not seen yet.

    Only for targets with screen_names. Fetches the venue page when a show appears that
    hasn't been looked up, and re-checks unlisted ones every SCREEN_LOOKUP_RETRY seconds.
    Returns the venue details it fetched ({} if none), so an alert can reuse them."""
    if session is None or not target.get("screen_names"):
        return {}
    screens = state.setdefault("screens", {})
    venue, shows = target_venue(parsed, target)
    unknown = [s["session"] for s in shows if s["session"] and s["session"] not in screens]
    if not unknown:
        return {}
    fresh = [x for x in unknown if x not in _LOOKUP["tried"]]
    page = target.get("venue_url") or target["label"]   # targets at one venue share its page
    last = _LOOKUP["at"].get(page)
    if not fresh and last is not None and time.monotonic() - last < SCREEN_LOOKUP_RETRY:
        return {}
    details = venue_details(session, target)
    _LOOKUP["at"][page] = time.monotonic()
    _LOOKUP["tried"].update(unknown)
    found = 0
    for sid in unknown:
        info = details.get(sid)
        if info and info.get("screen_name"):
            screens[sid] = info["screen_name"]
            found += 1
    if found:
        save_state(state)
    log.info("%s: looked up %d new show(s) on the venue page, %d identified", target["label"],
             len(unknown), found)
    return details


def handle_page(parsed, state, session, dry_run):
    """Send whatever alerts this page calls for. Returns True when there is nothing left to watch."""
    if not parsed["date_open"]:
        log.info("date %s not open yet (page date %s, strip %s)", DATE_CODE, parsed["page_date"] or "?",
                 ",".join(parsed["strip_dates"][:7]) or "-")
        return False

    fetched = {t["label"]: lookup_screens(t, parsed, state, session) for t in TARGETS}
    matches = find_matches(parsed, screens=state.setdefault("screens", {}))
    for t in TARGETS:
        if t["label"] not in matches:
            continue
        venue, shows = matches[t["label"]]
        events = show_events(t, shows, state)
        if not events:
            remember(t, shows, state)
            continue
        details = fetched.get(t["label"]) or (venue_details(session, t) if session is not None else {})
        ok = True
        if len(events) > MAX_SEPARATE_ALERTS:
            click, actions = links(t, venue, [show for show, _ in events])
            title, msg = build_group_alert(t, venue, events, details)
            ok = notify(title, msg, click=click, priority=5, tags=[], actions=actions, dry_run=dry_run)
        else:
            for show, kind in events:
                title, msg = build_show_alert(t, venue, show, kind, show_info(details, show))
                click, actions = links(t, venue, [show])
                ok = notify(title, msg, click=click, priority=5, tags=[], actions=actions,
                            dry_run=dry_run) and ok
        if ok:   # if sending failed, try again next poll
            state["alerted"].add(t["label"])
            remember(t, shows, state)
            save_state(state)

    if "__date_open__" not in state["alerted"]:
        if not matches:
            msg = (f"📅 {nice_date()} is now bookable in {CITY}\n"
                   f"🎬 {MOVIE_NAME}: {len(parsed['venues'])} cinemas, {parsed['shows_on_date']} shows\n"
                   f"👀 None of your screens yet. Still watching.")
            if notify(f"📅 Date open · {MOVIE_NAME}", msg, click=PRIMARY_URL, priority=4,
                      actions=[{"action": "view", "label": "All cinemas", "url": PRIMARY_URL}],
                      dry_run=dry_run):
                state["alerted"].add("__date_open__")
                save_state(state)
        else:
            state["alerted"].add("__date_open__")   # a screen alert already told you the date opened
            save_state(state)

    summary = "; ".join(f"{k}: {len(v[1])} shows" for k, v in matches.items()) or "none"
    log.info("date open: %d venues, %d shows; watched screens: %s", len(parsed["venues"]),
             parsed["shows_on_date"], summary)
    all_done = all(t["label"] in state["alerted"] for t in TARGETS)
    return all_done and STOP_AFTER_FIRST_ALERTS


def startup_summary(parsed, state, dry_run):
    """One alert listing every show on DATE_CODE at the watched cinemas; 👉 marks the watched screens."""
    title = f"👀 Watcher started · {nice_date()}"
    if not parsed["date_open"]:
        notify(title, f"🎬 {MOVIE_NAME} · {CITY}\n📅 {nice_date()} is not bookable yet.\n"
                      f"⏱️ Checking every {POLL_SECONDS}s.",
               click=PRIMARY_URL, priority=3, dry_run=dry_run)
        return
    screens = state.get("screens", {})
    lines = [f"🎬 {MOVIE_NAME} · {CITY}"]
    done_venues, watched_count = set(), 0
    for t in TARGETS:
        venue, shows = target_venue(parsed, t)
        if venue is None:
            lines.append(f"\n📍 {t['label']}: not listed yet")
            continue
        key = venue["code"] or venue["name"]
        if key in done_venues:
            continue
        done_venues.add(key)
        venue_targets = [x for x in TARGETS if venue_matches(x, venue)]
        lines.append(f"\n📍 {short_venue(venue['name'])}")
        if not shows:
            lines.append("  no shows yet")
        for s in shows:
            name = screens.get(s["session"], "")
            watched = any(screen_matches(x, s, name) for x in venue_targets)
            watched_count += watched
            where = " · ".join(p for p in (name, s["screen"] or s["section"]) if p) or "?"
            lines.append(f"{'👉' if watched else '•'} {s['time']} · {where} · {avail_label(s['avail'])}")
    lines.append(f"\n👉 = your screens ({watched_count or 'none yet'})")
    lines.append(f"⏱️ Checking every {POLL_SECONDS}s.")
    notify(title, "\n".join(lines), click=PRIMARY_URL, priority=3,
           actions=[{"action": "view", "label": "All cinemas", "url": PRIMARY_URL}], dry_run=dry_run)


# --------------------------------------------------------------------- main

def keep_pc_awake():
    """Ask Windows not to idle-sleep while this process runs. Released automatically on exit."""
    if not KEEP_PC_AWAKE or os.name != "nt":
        return
    try:
        import ctypes
        ES_CONTINUOUS, ES_SYSTEM_REQUIRED = 0x80000000, 0x00000001
        if ctypes.windll.kernel32.SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED):
            log.info("keeping the PC awake while the watcher runs")
        else:
            log.warning("could not ask Windows to stay awake")
    except Exception as e:
        log.warning("could not ask Windows to stay awake: %s", e)


def next_wait(base):
    return max(MIN_POLL_SECONDS, base + random.uniform(-JITTER_SECONDS, JITTER_SECONDS))


def run(args):
    global _DRY_RUN
    _DRY_RUN = args.dry_run
    if NTFY_TOPIC.startswith("CHANGE-ME") and not args.dry_run:
        sys.exit("Set NTFY_TOPIC at the top of bms_watch.py first (or use --dry-run).")
    if not PRIMARY_URL.startswith("http"):
        sys.exit("Paste your BookMyShow movie link into PRIMARY_URL at the top of bms_watch.py first.")
    keep_pc_awake()
    session = make_session()
    state = load_state()
    if state["alerted"]:
        log.info("already alerted (from %s): %s", state_path(), ", ".join(sorted(state["alerted"])))

    polls = 0
    last_heartbeat = time.monotonic()
    last_status = "starting"
    block_backoff = BLOCK_BACKOFF_START
    blocked_alerted = False
    error_streak = 0
    parse_fail_streak = 0
    parse_alerted = False
    http_status = None     # last HTTP status seen, e.g. "200" or "403"
    summary_sent = False   # the startup showtimes alert goes out after the first good poll

    log.info("watching %s for %s on %s; targets: %s", MOVIE_NAME, CITY, DATE_LABEL,
             "; ".join(t["label"] for t in TARGETS))
    while True:
        polls += 1
        wait = next_wait(POLL_SECONDS)
        r, note, alert_sent = None, "", False
        try:
            r = fetch(session, PRIMARY_URL)
            note = "OK"
            parsed = parse_showtimes(r.text)
            if blocked_alerted:
                log.info("no longer blocked")
            block_backoff, blocked_alerted = BLOCK_BACKOFF_START, False
            error_streak = parse_fail_streak = 0
            done = handle_page(parsed, state, session, args.dry_run)
            if STARTUP_SUMMARY and not summary_sent:
                startup_summary(parsed, state, args.dry_run)
                summary_sent = True
            last_status = "date open" if parsed["date_open"] else "date not open"
            if done:
                log.info("all targets alerted; stopping (STOP_AFTER_FIRST_ALERTS is True)")
                return
        except Blocked as e:
            r = e.response if e.response is not None else r
            note = r.verdict if r is not None and hasattr(r, "verdict") else "BLOCKED"
            last_status = f"blocked ({e})"
            log.warning("blocked: %s; backing off %ds", e, block_backoff)
            if not blocked_alerted:
                was = f" (was {http_status})" if http_status and http_status != status_key(r) else ""
                notify("⚠️ BookMyShow watcher: I'm being blocked",
                       f"Got {e}{was}. Backing off (starting at {block_backoff // 60} min, doubling). "
                       f"Not trying to get around it. Check the page yourself.",
                       click=PRIMARY_URL, priority=3, dry_run=args.dry_run)
                blocked_alerted = alert_sent = True
            wait = next_wait(block_backoff)
            block_backoff = min(block_backoff * 2, BLOCK_BACKOFF_MAX)
        except PageError as e:
            r = e.response if e.response is not None else r
            note = "PARSE ERROR" if note == "OK" else getattr(r, "verdict", "PAGE ERROR")
            parse_fail_streak += 1
            error_streak += 1
            last_status = f"page error ({e})"
            log.warning("unexpected page: %s (streak %d)", e, parse_fail_streak)
            if parse_fail_streak >= PARSE_FAIL_ALERT_AFTER and not parse_alerted:
                notify("⚠️ BookMyShow watcher: can't read the page",
                       f"{parse_fail_streak} polls in a row failed ({e}). The site layout may have "
                       f"changed; the script may need an update. Still retrying.",
                       click=PRIMARY_URL, priority=3, dry_run=args.dry_run)
                parse_alerted = True
            wait = next_wait(min(POLL_SECONDS * 2 ** min(error_streak - 1, 4), ERROR_BACKOFF_MAX))
        except requests.RequestException as e:
            r, note = None, type(e).__name__
            error_streak += 1
            last_status = f"network error ({type(e).__name__})"
            log.warning("network error: %s (streak %d)", e, error_streak)
            wait = next_wait(min(POLL_SECONDS * 2 ** min(error_streak - 1, 4), ERROR_BACKOFF_MAX))
        except Exception as e:  # last resort: log and keep going
            note = f"ERROR ({type(e).__name__})"
            error_streak += 1
            last_status = "unexpected error"
            log.exception("unexpected error")
            wait = next_wait(min(POLL_SECONDS * 2 ** min(error_streak - 1, 4), ERROR_BACKOFF_MAX))

        poll_line(r, note)
        # One alert per change of HTTP status (e.g. 200 -> 403, 403 -> 200). Network errors
        # with no response are not a status, so they never count as a change.
        key = status_key(r)
        if key is not None:
            if http_status is not None and key != http_status and not alert_sent:
                back = key == "200"
                notify("✅ BookMyShow responding normally again" if back
                       else "ℹ️ BookMyShow status changed",
                       f"HTTP status {http_status} → {key}"
                       + (f" ({note})." if note and note not in key else "."),
                       click=PRIMARY_URL, priority=3, tags=["information_source"],
                       dry_run=args.dry_run)
            if key != http_status:
                log.info("HTTP status %s -> %s", http_status or "start", key)
            http_status = key

        if args.once:
            return
        if time.monotonic() - last_heartbeat >= HEARTBEAT_SECONDS:
            log.info("heartbeat: still running, %d polls, HTTP %s, last: %s, alerted: %s", polls,
                     http_status or "-", last_status,
                     ", ".join(sorted(state["alerted"])) or "none")
            last_heartbeat = time.monotonic()
        time.sleep(wait)


def sample_alert(args):
    """Send one alert in the real format, built from a real show at the first target venue."""
    session = make_session()
    parsed = parse_showtimes(fetch(session, PRIMARY_URL).text)
    for t in TARGETS:
        venue = next((v for v in parsed["venues"] if venue_matches(t, v)), None)
        if not venue or not venue["shows"]:
            continue
        show = next((s for s in venue["shows"] if s["date"] == DATE_CODE), venue["shows"][0])
        info = show_info(venue_details(session, t), show)
        title, msg = build_show_alert(t, venue, show, "new", info)
        click, actions = links(t, venue, [show])
        notify("[SAMPLE] " + title, msg + "\n(Sample only: not your screen, nothing new opened)",
               click=click, priority=5, actions=actions, dry_run=args.dry_run)
        return
    sys.exit("No target venue is listed on the page, so there is nothing to build a sample from.")


def test_file(path):
    with open(path, encoding="utf-8", errors="replace") as f:
        parsed = parse_showtimes(f.read())
    print(f"date {DATE_CODE} open: {parsed['date_open']}  (page date {parsed['page_date']}, "
          f"date strip {parsed['strip_dates']})")
    print(f"{len(parsed['venues'])} venues, {parsed['shows_on_date']} shows on {DATE_CODE}")
    for t in TARGETS:
        venues = [v for v in parsed["venues"] if venue_matches(t, v)]
        print(f"\n[{t['label']}]")
        if not venues:
            print("  venue not listed")
            continue
        v = venues[0]
        print(f"  venue: {v['name']} ({v['code']})  {v['url'] or ''}")
        for s in v["shows"]:
            hit = "MATCH" if screen_matches(t, s) else "     "
            print(f"  {hit} {s['time']:>8}  {s['screen'] or '(no screen label)':<28} "
                  f"{s['section']:<28} {AVAIL_TEXT.get(s['avail'], s['avail'])}")


def main():
    p = argparse.ArgumentParser(description="Alert via ntfy when BookMyShow tickets open.")
    p.add_argument("--once", action="store_true", help="poll once and exit")
    p.add_argument("--dry-run", action="store_true", help="log alerts instead of sending them")
    p.add_argument("--sample-alert", action="store_true", help="send one example alert and exit")
    p.add_argument("--test-file", metavar="HTML", help="parse a saved page and print what matches")
    args = p.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)-7s %(message)s",
                        datefmt="%Y-%m-%d %H:%M:%S")
    ph = logging.StreamHandler()
    ph.setFormatter(logging.Formatter("%(asctime)s | %(message)s", datefmt="%H:%M:%S"))
    poll_log.addHandler(ph)
    poll_log.propagate = False
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8", errors="replace")
    if args.test_file:
        test_file(args.test_file)
        return
    if args.sample_alert:
        if NTFY_TOPIC.startswith("CHANGE-ME") and not args.dry_run:
            sys.exit("Set NTFY_TOPIC at the top of bms_watch.py first (or use --dry-run).")
        if not PRIMARY_URL.startswith("http"):
            sys.exit("Paste your BookMyShow movie link into PRIMARY_URL at the top of bms_watch.py first.")
        sample_alert(args)
        return
    try:
        run(args)
    except KeyboardInterrupt:
        log.info("stopped by user")


if __name__ == "__main__":
    main()
