import asyncio
import os
import re
import sys
from pathlib import Path

try:
    from playwright.async_api import async_playwright
except ImportError:
    print("Required package 'playwright' missing. Please run: pip install playwright && playwright install")
    sys.exit(1)

PROJECT_ROOT = Path(__file__).resolve().parent.parent
OUTPUT_FILE = PROJECT_ROOT / "list.txt"

MASTER_STREAM_URL = os.environ.get("SPORTS_FEED_SOURCE", "https://gostreameast.link")

LEAGUE_KEYWORDS = [
    ("WNBA", ["wnba"]),
    ("NCAAF", ["ncaaf", "college football", "cfb"]),
    ("NCAAB", ["ncaab", "college basketball", "march madness"]),
    ("NFL", ["nfl", "redzone", "red zone", "super bowl"]),
    ("NBA", ["nba"]),
    ("MLB", ["mlb", "baseball", "world series"]),
    ("NHL", ["nhl", "hockey", "stanley cup"]),
    ("MLS", ["mls"]),
    ("Premier League", ["premier league", "epl"]),
    ("UFC", ["ufc", "mma"]),
    ("F1", ["f1", "formula 1", "formula one", "grand prix"]),
    ("NASCAR", ["nascar"]),
    ("PGA", ["pga", "golf"]),
]

def resolve_league(title: str, url: str) -> str:
    text = (title + " " + url).lower()
    for league, keywords in LEAGUE_KEYWORDS:
        if any(re.search(r"\b" + re.escape(kw) + r"\b", text) for kw in keywords):
            return league
    return "Live Sports"

async def main():
    print(f"Connecting to master stream matrix: {MASTER_STREAM_URL}...")

    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=False)
        context = await browser.new_context(
            viewport={'width': 1280, 'height': 720},
            user_agent="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
        )
        page = await context.new_page()

        try:
            await page.goto(MASTER_STREAM_URL, timeout=45000, wait_until="load")
            print("Master page loaded successfully. Waiting 5 seconds for schedules to generate...")
            await page.wait_for_timeout(5000)
        except Exception as e:
            print(f"Network error loading master stream matrix: {e}")
            await browser.close()
            sys.exit(1)

        links = await page.locator("a").all()
        match_links = []

        print("Auditing page elements...")
        for link in links:
            href = await link.get_attribute("href")
            if href:
                text = await link.inner_text()
                text_clean = text.strip()
                href_lower = href.lower()

                # FIXED: Widened to match ANY event page link or mirror subpage automatically
                if ("-stream" in href_lower or "/live" in href_lower or "/" in href_lower) and href_lower != MASTER_STREAM_URL.lower() and len(href_lower) > len(MASTER_STREAM_URL) + 2:
                    full_url = href if href.startswith("http") else f"{MASTER_STREAM_URL.rstrip('/')}/{href}"
                    entry = {"title": text_clean or "Live Match Broadcast", "url": full_url}
                    if entry not in match_links and text_clean:
                        match_links.append(entry)

        print(f"Found {len(match_links)} scheduled matches. Commencing underlying stream capture...")
        scraped_channels = ["# Category | Title | StreamURL"]

        for match in match_links[:25]: # Checked up to 25 items for thorough coverage
            match_page = await context.new_page()
            captured_m3u8 = None

            def intercept_traffic(request):
                nonlocal captured_m3u8
                url = request.url
                if ".m3u8" in url and any(m in url for m in ["master", "playlist", "index", "m3u8"]):
                    captured_m3u8 = url

            match_page.on("request", intercept_traffic)
            print(f"Auditing network channels for: {match['title']}...")

            try:
                await match_page.goto(match['url'], timeout=20000, wait_until="domcontentloaded")
                await match_page.wait_for_timeout(6000)
            except Exception:
                pass
            finally:
                await match_page.close()

            league = resolve_league(match['title'], match['url'])
            cleaned_title = match['title'].replace("|", "-").strip()

            if captured_m3u8:
                scraped_channels.append(f"{league} | {cleaned_title} | {captured_m3u8}")
                print(f" -> SUCCESS: Intercepted media streaming hook: {captured_m3u8[:50]}...")
            else:
                # FIXED: If a scheduled game is offline/not active yet, save it using its web wrapper URL
                # This ensures the card still generates on your TV app screen so it's ready when the game starts!
                scraped_channels.append(f"{league} | {cleaned_title} | {match['url']}")
                print(f" -> Saved as scheduled placeholder event.")

        # Write out the compilation file directly into C:\Dev\projects\FreeStreamingHub\list.txt
        if len(scraped_channels) > 1:
            with open(OUTPUT_FILE, "w", encoding="utf-8") as f:
                f.write("\n".join(scraped_channels) + "\n")
            print(f"\nTask complete! Unified list successfully compiled into '{OUTPUT_FILE}'.")
        else:
            print("\nVerification phase complete. No lines were written.")

        await browser.close()

if __name__ == "__main__":
    asyncio.run(main())
