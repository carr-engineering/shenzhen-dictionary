"""python3 -m unittest discover -s ci : the store image upload against stand-ins for both stores."""
import contextlib
import hashlib
import io
import tempfile
import unittest
from pathlib import Path

import store_images


def jpeg(width: int, height: int, tag: str) -> bytes:
    """The shortest file store_images.size() reads: a comment, then a frame header."""
    note = tag.encode()
    return (b"\xff\xd8\xff\xfe" + (len(note) + 2).to_bytes(2, "big") + note + b"\xff\xc0\x00\x11\x08"
            + height.to_bytes(2, "big") + width.to_bytes(2, "big") + b"\0" * 10)


class AppStore:
    """The part of the App Asset Library the upload uses."""
    SPECS = {"phone": (1206, 2622), "duo": (2034, 1398), "banner": (3840, 2560)}

    def __init__(self, fail: str = "") -> None:
        self.library, self.placements, self.uploads, self.log, self.fail = {}, {}, {}, [], fail

    def upload(self, method, url, headers, data):
        self.uploads[url] = self.uploads.get(url, b"") + data

    def call(self, method, path, json=None, params=None, **_):
        self.log.append((method, path))
        data = (json or {}).get("data", {})
        match (method, path.split("/")[1:]):
            case "GET", ["appStoreVersions", _, "appStoreVersionLocalizations"]:
                return {"data": [{"id": "loc", "attributes": {"locale": "en-US"}}]}
            case "GET", ["appAssetLibraryRefData"]:
                kinds = {"APP_SCREENSHOT": ["phone", "duo"], "APP_STORE_SEARCH_RESULTS_ASSET": ["banner"]}
                return {"data": [{"attributes": {
                    "imageSpecs": [{"specId": k, "dimensions": {"minWidth": w, "maxWidth": w, "minHeight": h, "maxHeight": h}}
                                   for k, (w, h) in self.SPECS.items()],
                    "placementTypes": [{"placementTypeId": t, "specMappings": [
                        {"placementGroupId": g.upper(), "specs": [g]} for g in groups]} for t, groups in kinds.items()]}}]}
            case "GET", ["apps", _, "assetLibrary"]:
                return {"data": {"id": "lib"}}
            case "GET", ["appStoreVersionLocalizations", "loc", "placements"]:
                shown = self.placements.get(params["filter[placementGroup]"], [])
                return {"data": [{"id": p, "relationships": {"image": {"data": {"id": i}}}} for p, i in shown],
                        "included": [{"id": i, "attributes": {"referenceName": self.library[i]["name"]}} for _, i in shown]}
            case "GET", ["appAssetLibraries", "lib", "images"]:
                return {"data": [{"id": i, "attributes": {"state": v["state"]}} for i, v in self.library.items()
                                 if v["name"] == params["filter[referenceName]"]]}
            case "POST", ["appAssetLibraryImages"]:
                a, new = data["attributes"], f"image{len(self.library)}"
                self.library[new] = {"name": a["referenceName"], "state": "AWAITING_UPLOAD", "size": a["fileSize"]}
                half = a["fileSize"] // 2
                return {"data": {"id": new, "attributes": {"uploadOperations": [
                    {"method": "PUT", "url": new, "offset": o, "length": n, "requestHeaders": []}
                    for o, n in ((0, half), (half, a["fileSize"] - half))]}}}
            case "PATCH", ["appAssetLibraryImages", image]:
                item = self.library[image]
                assert len(self.uploads[image]) == item["size"]
                item["state"] = "FAILED" if self.fail and self.fail in item["name"] else "PREPARE_FOR_SUBMISSION"
                return {}
            case "GET", ["appAssetLibraryImages", image]:
                return {"data": {"attributes": {"state": self.library[image]["state"], "stateDetails": "bad"}}}
            case "DELETE", ["appAssetLibraryPlacements", old]:
                for group in self.placements.values():
                    group[:] = [p for p in group if p[0] != old]
                return {}
            case "POST", ["appAssetLibraryPlacements"]:
                new = f"placement{len(self.log)}"
                self.placements.setdefault(data["attributes"]["placementGroup"], []).insert(
                    0, (new, data["relationships"]["image"]["data"]["id"]))   # wrong order until it is set
                return {"data": {"id": new}}
            case "POST", ["appAssetLibraryPlacementOrderingRequests"]:
                order = [p["id"] for p in data["relationships"]["orderedPlacements"]["data"]]
                self.placements[data["attributes"]["placementGroup"]].sort(key=lambda p: order.index(p[0]))
                return {}
        raise AssertionError(f"unexpected {method} {path}")

    def shown(self, group):
        return [self.library[i]["name"].split(" ")[0].rsplit("/", 1)[-1] for _, i in self.placements.get(group, [])]


class StoreImagesTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.addCleanup(setattr, store_images, "ROOT", store_images.ROOT)
        store_images.ROOT = Path(folder.name)
        self.out = io.StringIO()
        redirect = contextlib.redirect_stdout(self.out)
        redirect.__enter__()
        self.addCleanup(redirect.__exit__, None, None, None)

    def write(self, path, width=1206, height=2622, tag="1"):
        file = store_images.ROOT / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_bytes(jpeg(width, height, path + tag))
        return file

    def app_store(self, store):
        store_images.sync_app_store(store, "app", "version", sleep=lambda _: None)

    def test_every_device_and_the_banner_reach_their_own_group_in_order(self):
        for name in ("01-hero", "02-widgets", "03-ocr"):
            self.write(f"appstore/en-US/iphone/{name}.jpg")
        self.write("appstore/en-US/duo-outer/01-hero.jpg", 2034, 1398)
        self.write("appstore/en-US/search-banner.jpg", 3840, 2560)
        store = AppStore()
        self.app_store(store)
        self.assertEqual(store.shown("PHONE"), ["01-hero", "02-widgets", "03-ocr"])
        self.assertEqual(store.shown("DUO"), ["01-hero"])
        self.assertEqual(store.shown("BANNER"), ["search-banner"])

    def test_unchanged_images_are_left_alone_and_a_changed_one_is_the_only_upload(self):
        self.write("appstore/en-US/iphone/01-hero.jpg")
        self.write("appstore/en-US/iphone/02-ocr.jpg")
        store = AppStore()
        self.app_store(store)
        store.log.clear()
        self.app_store(store)
        self.assertEqual({m for m, _ in store.log}, {"GET"})
        self.write("appstore/en-US/iphone/02-ocr.jpg", tag="2")
        store.log.clear()
        self.app_store(store)
        self.assertEqual(sum(c == ("POST", "/appAssetLibraryImages") for c in store.log), 1)
        self.assertEqual(store.shown("PHONE"), ["01-hero", "02-ocr"])

    def test_a_refused_image_stops_before_the_old_ones_are_taken_down(self):
        self.write("appstore/en-US/iphone/01-hero.jpg")
        store = AppStore()
        self.app_store(store)
        self.write("appstore/en-US/iphone/01-hero.jpg", tag="2")
        store.fail = "01-hero"
        with self.assertRaises(SystemExit):
            self.app_store(store)
        self.assertEqual(store.shown("PHONE"), ["01-hero"])

    def test_a_size_apple_does_not_list_is_a_warning(self):
        self.write("appstore/en-US/duo-inner/01-hero.jpg", 2007, 2853)
        store = AppStore()
        self.app_store(store)
        self.assertEqual(store.library, {})
        self.assertIn("::warning::", self.out.getvalue())

    def test_a_language_the_app_store_page_lacks_is_a_warning(self):
        self.write("appstore/en-US/iphone/01-hero.jpg")
        self.write("appstore/zh-Hans/iphone/01-say.jpg")
        store = AppStore()
        self.app_store(store)
        self.assertEqual(store.shown("PHONE"), ["01-hero"])
        self.assertIn("no zh-Hans texts", self.out.getvalue())

    def test_play_has_the_chinese_images_under_its_own_language_names(self):
        for locale in ("en-US", "zh-Hans", "zh-Hant"):
            self.write(f"play/{locale}/phone/01-hero.jpg")
        posted = []

        def call(method, url, data=None, **_):
            if url == "api/listings":
                return {"listings": [{"language": name} for name in ("en-US", "zh-TW", "zh-HK")]}
            if method == "POST":
                posted.append(url.split("/")[2])
            return {}

        store_images.sync_play(call, "api", "upload")
        self.assertEqual(posted, ["en-US", "zh-TW", "zh-HK"])
        self.assertIn("no zh-Hans texts", self.out.getvalue())

    def test_play_replaces_only_what_changed_and_skips_forms_its_api_lacks(self):
        live = {"phoneScreenshots": [], "featureGraphic": []}
        calls = []

        def call(method, url, data=None, **_):
            if url == "api/listings":
                return {"listings": [{"language": "en-US"}]}
            kind = url.split("?")[0].rsplit("/", 1)[-1]
            calls.append((method, kind))
            if method == "GET":
                return {"images": [{"sha256": h} for h in live[kind]]}
            if method == "DELETE":
                live[kind] = []
            else:
                live[kind].append(hashlib.sha256(data).hexdigest())
            return {}

        files = [self.write(f"play/en-US/phone/{n}.jpg") for n in ("01-hero", "02-ocr")]
        self.write("play/en-US/foldable/01-hero.jpg")
        self.write("play/en-US/feature.jpg", 1024, 500)
        store_images.sync_play(call, "api", "upload")
        self.assertEqual(live["phoneScreenshots"], [hashlib.sha256(f.read_bytes()).hexdigest() for f in files])
        calls.clear()
        store_images.sync_play(call, "api", "upload")
        self.assertEqual(calls, [("GET", "phoneScreenshots"), ("GET", "featureGraphic")])

    def test_the_images_in_the_repository_fit_the_stores(self):
        root = Path(store_images.__file__).resolve().parent.parent / "store" / "images"
        want = {"appstore/en-US/iphone": (1206, 2622), "appstore/en-US/ipad13": (2064, 2752),
                "appstore/en-US/duo-outer": (2034, 1398), "appstore/en-US/duo-inner": (2007, 2853),
                "play/en-US/phone": (1080, 1920), "play/en-US/tablet7": (1080, 1920), "play/en-US/tablet10": (2560, 1440)}
        for folder, size in ((f.replace("en-US", locale), s) for f, s in want.items() for locale in ("en-US", "zh-Hans", "zh-Hant")):
            files = store_images.images(root / folder)
            self.assertTrue(1 <= len(files) <= (10 if folder.startswith("appstore") else 8), folder)
            for f in files:
                self.assertEqual(store_images.size(f), size, f)
                self.assertLess(f.stat().st_size, 8_000_000, f)
        for locale in ("en-US", "zh-Hans", "zh-Hant"):
            self.assertEqual(store_images.size(root / f"appstore/{locale}/search-banner.jpg"), (3840, 2560))
            self.assertEqual(store_images.size(root / f"play/{locale}/feature.jpg"), (1024, 500))


if __name__ == "__main__":
    unittest.main()
