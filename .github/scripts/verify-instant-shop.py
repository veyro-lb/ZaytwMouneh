#!/usr/bin/env python3
"""Check the live instant shop against this checkout, not stale version literals."""
import hashlib
import time
import sys
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import urljoin, urlsplit
from urllib.request import Request, urlopen

BASE = "https://zaytwmouneh.com/"
ASSETS = {
    "app.js": ("addBundle(items,budget)", "window.ZWM_INSTANT_SHOP=Object.freeze"),
    "instant-shop-v1.js": ("Homepage quick-shop",),
    "instant-shop-v1.css": ("homepage quick-shop",),
    "pantry-tools-v1.js": ("Budget selections and curated taste filters",),
}


class Home(HTMLParser):
    def __init__(self, html):
        super().__init__()
        self.section = False
        self.assets = {}
        self.feed(html)

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if attrs.get("id") == "instant-shop":
            self.section = True
        source = attrs.get("src") if tag == "script" else attrs.get("href") if tag == "link" else None
        if not source:
            return
        url = urlsplit(urljoin(BASE, source))
        name = url.path.lstrip("/")
        if name in ASSETS and url.scheme == "https" and url.netloc == urlsplit(BASE).netloc:
            if name in self.assets:
                raise ValueError(f"Duplicate feature asset: {name}")
            self.assets[name] = url.geturl()


def validate_home(html):
    home = Home(html)
    if not home.section or set(home.assets) != set(ASSETS):
        raise ValueError("Missing instant shop section or feature assets")
    return home.assets


def verify_assets(expected, fetch):
    for name, url in expected.items():
        local = Path("public", name).read_bytes()
        remote = fetch(url)
        if not all(marker.encode() in local and marker.encode() in remote for marker in ASSETS[name]):
            raise ValueError(f"Missing feature marker: {name}")
        if hashlib.sha256(local).digest() != hashlib.sha256(remote).digest():
            raise ValueError(f"Published asset differs from checkout: {name}")


def fetch(url):
    req = Request(url, headers={"Cache-Control": "no-cache", "User-Agent": "ZWM production verification"})
    with urlopen(req, timeout=10) as response:
        return response.read()


def main():
    expected = validate_home(Path("public/index.html").read_text(encoding="utf-8"))
    for attempt in range(1, 16):
        print(f"Production publish probe {attempt}/15", flush=True)
        try:
            actual = validate_home(fetch(BASE + "?instant_check=" + str(time.time_ns())).decode("utf-8"))
            if actual != expected:
                raise ValueError("Published feature URLs differ from the checked-out homepage")
            verify_assets(expected, fetch)
        except (OSError, ValueError) as exc:
            print(f"Not yet verified: {exc}", flush=True)
            if attempt < 15:
                time.sleep(12)
        else:
            print("Production verified: feature URLs and all four published assets match checkout.")
            return
    raise SystemExit("::error::Could not match the live instant shop to this checkout. Check deployment and caching.")


def self_test():
    expected = validate_home(Path("public/index.html").read_text(encoding="utf-8"))

    def fixture(url):
        return Path("public", urlsplit(url).path.lstrip("/")).read_bytes()

    verify_assets(expected, fixture)
    try:
        verify_assets(expected, lambda url: fixture(url) + b"modified")
    except ValueError:
        pass
    else:
        raise AssertionError("Modified asset was accepted")
    try:
        validate_home("<html></html>")
    except ValueError:
        pass
    else:
        raise AssertionError("Missing feature was accepted")
    print("Instant shop verification fixtures passed")


if __name__ == "__main__":
    if "--self-test" in sys.argv:
        self_test()
    else:
        main()
