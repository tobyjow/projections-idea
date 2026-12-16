#!/usr/bin/env python3
"""Optional Playwright parity check of synthetic HTML exports. Does not exercise IDEA/JCEF."""
import argparse
from pathlib import Path
from playwright.sync_api import expect, sync_playwright


def inspect(browser, file, target, chinese):
    labels = ("差异", "并排", "动画", "滑动对比", "变化", "全部", "筛选", "设置") if chinese else (
        "Diff", "Side by side", "Animated", "Swipe", "Changes", "All", "Filter", "Settings")
    diff, side, animated, swipe, changes, all_items, filter_label, settings = labels
    page = browser.new_page()
    page.set_default_timeout(10_000)
    errors, http = [], []
    page.on("pageerror", lambda error: errors.append(str(error)))
    page.on("request", lambda request: http.append(request.url) if request.url.startswith(("http:", "https:")) else None)
    try:
        page.goto(file.as_uri())
        radio = lambda name: page.get_by_role("radio", name=name, exact=True)
        expect(radio(diff)).to_have_attribute("aria-checked", "true")
        frame = page.frame_locator("iframe").first
        expect(frame.locator("svg").first).to_be_visible()
        drawing = frame.locator("body").inner_text()
        sentinel = "p98" if target == "java-packages" else "fixture"
        if sentinel not in drawing:
            raise AssertionError(f"{file}: missing rendered graph marker {sentinel!r}")
        visible_buttons = tuple(page.get_by_role("radio").all_text_contents())
        if chinese:
            expect(page.locator("html")).to_have_attribute("lang", "zh-CN")
            palette = frame.locator("html").evaluate(
                "e => [getComputedStyle(e).colorScheme, getComputedStyle(e).getPropertyValue('--projections-color-bg').trim()]")
            if palette != ["dark", "#24272b"]:
                raise AssertionError(f"{file}: adapted renderer palette not applied: {palette}")
        if target == "java-packages":
            radio(all_items).click()
            expect(radio(all_items)).to_have_attribute("aria-checked", "true")
            radio(changes).click()
            expect(radio(changes)).to_have_attribute("aria-checked", "true")
        for mode in (side, animated, swipe, diff):
            radio(mode).click()
            expect(radio(mode)).to_have_attribute("aria-checked", "true")
            if mode == side:
                expect(page.locator("iframe")).to_have_count(2)
        expect(page.frame_locator("iframe").first.locator("svg").first).to_be_visible()
        page.get_by_role("button", name=filter_label, exact=True).click()
        search = page.get_by_role("searchbox")
        expect(search).to_be_visible()
        search.fill(sentinel)
        expect(search).to_have_value(sentinel)
        search.fill("")
        expect(search).to_have_value("")
        button = page.get_by_role("button", name=settings, exact=True)
        button.click()
        expect(button).to_have_attribute("aria-expanded", "true")
        button.click()
        expect(button).to_have_attribute("aria-expanded", "false")
        if errors or http:
            raise AssertionError(f"{file}: browser errors {errors}, external requests {http}")
        return visible_buttons, drawing
    finally:
        page.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("fixtures", type=Path)
    parser.add_argument("--chromium", type=Path, help="Optional Chromium binary instead of Playwright's downloaded one")
    args = parser.parse_args()
    with sync_playwright() as api:
        options = {"executable_path": str(args.chromium.resolve())} if args.chromium else {}
        with api.chromium.launch(**options) as browser:
            for target in ("java-packages", "maven-dependencies"):
                for suffix in ("", "-dark-zh"):
                    results = [inspect(browser, (args.fixtures / target / f"{arm}{suffix}.html").resolve(),
                                       target, bool(suffix)) for arm in ("official", "rebuilt")]
                    if results[0] != results[1]:
                        raise AssertionError(f"{target}{suffix}: visible graph or toolbar text changed")
                    print(f"PASS: {target}{suffix} (file://, graph, view modes, filters and settings)", flush=True)


if __name__ == "__main__":
    main()
