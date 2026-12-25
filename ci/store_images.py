"""Puts the store images of store/images/ on the App Store and Google Play listings.

    store/images/appstore/<locale>/<device>/NN-<slide>.jpg    screenshots, in order
    store/images/appstore/<locale>/search-banner.jpg          the App Store's search results image
    store/images/play/<locale>/{phone,tablet7,tablet10}/      screenshots, in order
    store/images/play/<locale>/feature.jpg                    the feature graphic

<locale> is en-US, zh-Hans or zh-Hant. The App Store knows them by these names; Google Play has its Chinese
listings by region, so each folder goes to its listings in PLAY_LISTINGS. A language the store page does not
have yet is a warning: its texts come first, in App Store Connect or Play Console.

The release scripts (appstore-submit.py, play-upload.py) call these with the version or edit they have
open, so new images go live with the release that carries them. A group whose images are already the
ones in the store is left alone. New images are uploaded and checked before old ones are taken down, and
any failure stops the release script before it submits, so the live listing is never left half changed.
"""
import hashlib
import itertools
import struct
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent / "store" / "images"
PLAY_LISTINGS = {"zh-Hans": ["zh-CN"], "zh-Hant": ["zh-TW", "zh-HK"]}
PLAY_FORMS = {"phone": "phoneScreenshots", "tablet7": "sevenInchScreenshots", "tablet10": "tenInchScreenshots"}


def size(path: Path) -> tuple[int, int]:
    """Width and height of a JPEG or PNG."""
    data = path.read_bytes()
    if data[:8] == b"\x89PNG\r\n\x1a\n":
        return struct.unpack(">II", data[16:24])
    at = 2
    while at < len(data):
        marker, length = data[at + 1], struct.unpack(">H", data[at + 2:at + 4])[0]
        if marker in (0xC0, 0xC1, 0xC2):
            height, width = struct.unpack(">HH", data[at + 5:at + 9])
            return width, height
        at += 2 + length
    raise SystemExit(f"{path}: not a JPEG or PNG")


def images(folder: Path) -> list[Path]:
    return sorted(p for p in folder.glob("*.jpg")) if folder.is_dir() else []


# App Store: the App Asset Library (App Store Connect API 4.5). An image is uploaded once into the app's
# library and a placement puts it on the version's page.

def reference_name(path: Path) -> str:
    """Names the exact file, so an image already in the library is found again and not uploaded twice."""
    name = path.relative_to(ROOT / "appstore").with_suffix("").as_posix()
    return f"{name} {hashlib.sha256(path.read_bytes()).hexdigest()[:12]}"


def placement_group(ref: dict, placement_type: str, width: int, height: int) -> str | None:
    """The device group that takes images of this size, or None. Read from Apple's catalogue, never hard-coded."""
    specs = {s["specId"]: s["dimensions"] for s in ref["imageSpecs"]}

    def fits(spec: str) -> bool:
        d = specs.get(spec)
        return bool(d) and d["minWidth"] <= width <= d["maxWidth"] and d["minHeight"] <= height <= d["maxHeight"]

    groups = [m["placementGroupId"] for t in ref["placementTypes"] if t["placementTypeId"] == placement_type
              for m in t["specMappings"] if any(fits(s) for s in m["specs"])]
    if len(groups) > 1:
        raise SystemExit(f"{placement_type} {width}x{height} fits several device groups: {groups}")
    return groups[0] if groups else None


def sync_app_store(asc, app: str, version: str, sleep=time.sleep) -> None:
    """Shows the images of store/images/appstore on [version], which must be editable."""
    localizations = {loc["attributes"]["locale"]: loc["id"] for loc in
                     asc.call("GET", f"/appStoreVersions/{version}/appStoreVersionLocalizations")["data"]}
    ref = asc.call("GET", "/appAssetLibraryRefData")["data"][0]["attributes"]
    library = asc.call("GET", f"/apps/{app}/assetLibrary")["data"]["id"]
    for folder in sorted(p for p in (ROOT / "appstore").iterdir() if p.is_dir()):
        localization = localizations.get(folder.name)
        if not localization:
            print(f"::warning::the App Store page has no {folder.name} texts yet; its images were not uploaded")
            continue
        groups = [(images(d), "APP_SCREENSHOT", "APP_SCREENSHOTS_AND_PREVIEWS")
                  for d in sorted(folder.iterdir()) if d.is_dir()]
        banner = folder / "search-banner.jpg"
        if banner.exists():
            groups.append(([banner], "APP_STORE_SEARCH_RESULTS_ASSET", "CREATIVE_ASSETS"))
        for files, placement_type, category in groups:
            if files:
                _place(asc, ref, library, localization, files, placement_type, category, sleep)


def _place(asc, ref, library, localization, files, placement_type, category, sleep) -> None:
    sizes = {size(f) for f in files}
    if len(sizes) != 1:
        raise SystemExit(f"{files[0].parent}: images of different sizes {sizes}")
    width, height = sizes.pop()
    group = placement_group(ref, placement_type, width, height)
    if group is None:   # a device or placement Apple's API does not offer: not worth holding up a release
        print(f"::warning::the App Store API takes no {placement_type} of {width}x{height}; "
              f"upload {files[0].parent.relative_to(ROOT)} in App Store Connect by hand")
        return
    shown = asc.call("GET", f"/appStoreVersionLocalizations/{localization}/placements", params={
        "filter[placementType]": placement_type, "filter[placementGroup]": group,
        "sort": "placementGroupPosition", "include": "image",
        "fields[appAssetLibraryImages]": "referenceName", "limit": 50})
    names = {i["id"]: i["attributes"].get("referenceName") for i in shown.get("included", [])}
    current = [names.get(((p.get("relationships", {}).get("image") or {}).get("data") or {}).get("id")) for p in shown["data"]]
    wanted = [reference_name(f) for f in files]
    if current == wanted:
        print(f"{group}: {len(files)} image(s) unchanged")
        return
    assets = [_library_image(asc, library, f, name, category) for f, name in zip(files, wanted)]
    _wait_processed(asc, assets, sleep)
    for old in shown["data"]:
        asc.call("DELETE", f"/appAssetLibraryPlacements/{old['id']}")
    parent = {"appStoreVersionLocalization": {"data": {"type": "appStoreVersionLocalizations", "id": localization}}}
    placed = [asc.call("POST", "/appAssetLibraryPlacements", json={"data": {
        "type": "appAssetLibraryPlacements",
        "attributes": {"placementType": placement_type, "placementGroup": group},
        "relationships": {"image": {"data": {"type": "appAssetLibraryImages", "id": asset}}, **parent}}})["data"]["id"]
        for asset in assets]
    if len(placed) > 1:
        asc.call("POST", "/appAssetLibraryPlacementOrderingRequests", json={"data": {
            "type": "appAssetLibraryPlacementOrderingRequests", "attributes": {"placementGroup": group},
            "relationships": {"orderedPlacements": {"data": [
                {"type": "appAssetLibraryPlacements", "id": p} for p in placed]}, **parent}}})
    print(f"{group}: {len(placed)} new image(s)")


def _library_image(asc, library: str, path: Path, name: str, category: str) -> str:
    """The library's copy of this file, uploaded if it is not there yet."""
    for found in asc.call("GET", f"/appAssetLibraries/{library}/images", params={"filter[referenceName]": name})["data"]:
        if found["attributes"]["state"] not in ("AWAITING_UPLOAD", "FAILED", "ARCHIVED"):
            return found["id"]
    data = path.read_bytes()
    image = asc.call("POST", "/appAssetLibraryImages", json={"data": {
        "type": "appAssetLibraryImages",
        "attributes": {"fileName": path.name, "fileSize": len(data), "category": category, "referenceName": name},
        "relationships": {"assetLibrary": {"data": {"type": "appAssetLibraries", "id": library}}}}})["data"]
    for op in image["attributes"]["uploadOperations"]:
        asc.upload(op["method"], op["url"], {h["name"]: h["value"] for h in op["requestHeaders"]},
                   data[op["offset"]:op["offset"] + op["length"]])
    asc.call("PATCH", f"/appAssetLibraryImages/{image['id']}", json={"data": {
        "type": "appAssetLibraryImages", "id": image["id"], "attributes": {"uploaded": True}}})
    return image["id"]


def _wait_processed(asc, assets: list[str], sleep) -> None:
    for asset in assets:
        for _ in range(60):
            a = asc.call("GET", f"/appAssetLibraryImages/{asset}")["data"]["attributes"]
            if a["state"] == "FAILED":
                raise SystemExit(f"Apple refused {a.get('fileName')}: {a.get('stateDetails')}")
            if a["state"] not in ("AWAITING_UPLOAD", "UPLOAD_COMPLETE"):
                break
            sleep(5)
        else:
            raise SystemExit(f"{asset} was still being processed after 5 minutes")


# Google Play: part of the same edit as the release, so images and app go live together. Play's API has
# no foldable or Chromebook images; those folders are uploaded by hand in Play Console.

def sync_play(call, api: str, upload: str) -> None:
    """[api] and [upload] are the edit's URLs, .../applications/<package>/edits/<id>."""
    languages = {listing["language"] for listing in call("GET", f"{api}/listings").get("listings", [])}
    for folder in sorted(p for p in (ROOT / "play").iterdir() if p.is_dir()):
        listings = [name for name in PLAY_LISTINGS.get(folder.name, [folder.name]) if name in languages]
        if not listings:
            print(f"::warning::the Google Play page has no {folder.name} texts yet; its images were not uploaded")
        kinds = [(PLAY_FORMS[form], images(folder / form)) for form in PLAY_FORMS]
        feature = folder / "feature.jpg"
        kinds.append(("featureGraphic", [feature] if feature.exists() else []))
        for language, (kind, files) in itertools.product(listings, kinds):
            if not files:
                continue
            path = f"/listings/{language}/{kind}"
            shown = [i.get("sha256") for i in call("GET", api + path).get("images", [])]
            if shown == [hashlib.sha256(f.read_bytes()).hexdigest() for f in files]:
                print(f"{language} {kind}: {len(files)} image(s) unchanged")
                continue
            call("DELETE", api + path)
            for f in files:
                call("POST", f"{upload}{path}?uploadType=media", data=f.read_bytes(), headers={"Content-Type": "image/jpeg"})
            print(f"{language} {kind}: {len(files)} new image(s)")
