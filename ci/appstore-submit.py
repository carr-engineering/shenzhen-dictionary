# /// script
# requires-python = ">=3.11"
# dependencies = ["pyjwt[crypto]>=2.8", "requests>=2.32"]
# ///
"""Submits an uploaded iOS build for App Review, released automatically once approved.

    ASC_KEY_ID=… ASC_ISSUER_ID=… ASC_PRIVATE_KEY=<.p8 text> \\
      uv run ci/appstore-submit.py <bundle id> <version> <build number> <notes file>

1. Waits until App Store Connect has processed the build (<version> (<build number>)).
2. Finds the app's version in progress. One still waiting for review is taken back out of the
   queue, so the newest build replaces it; one already in review (or approved, waiting for
   release) is left alone and this build is not submitted: the next release picks it up.
3. Sets the version string, "release after approval", the build and the "What's New" text.
4. Puts the screenshots and the search banner of store/images/ on the version (store_images.py).
5. Submits it for review, together with the newest version of each asset pack named in ASSET_PACKS
   (space separated) that is not on the App Store yet: the build needs them (ARCH-212).

Apple refuses the submission while the listing is incomplete (screenshots, description, privacy
answers, age rating …); the error then names what is missing.
"""
import os
import sys
import time

import jwt
import requests

import store_images

API = "https://api.appstoreconnect.apple.com/v1"
EDITABLE = {"PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED", "INVALID_BINARY"}
QUEUED = {"WAITING_FOR_REVIEW", "READY_FOR_REVIEW"}
BUSY = {"IN_REVIEW", "PENDING_APPLE_RELEASE", "PENDING_DEVELOPER_RELEASE", "PROCESSING_FOR_DISTRIBUTION",
        "WAITING_FOR_EXPORT_COMPLIANCE", "ACCEPTED"}


class Client:
    def __init__(self) -> None:
        self.key = os.environ["ASC_PRIVATE_KEY"]
        if "BEGIN PRIVATE KEY" not in self.key:   # stored without its armour lines
            self.key = "-----BEGIN PRIVATE KEY-----\n" + self.key.strip() + "\n-----END PRIVATE KEY-----\n"
        self.key_id = os.environ["ASC_KEY_ID"].strip()
        self.issuer = os.environ["ASC_ISSUER_ID"].strip()
        self.session = requests.Session()
        self.expires = 0.0

    def _auth(self) -> None:
        now = time.time()
        if now < self.expires - 60:
            return
        self.expires = now + 15 * 60
        token = jwt.encode({"iss": self.issuer, "iat": int(now), "exp": int(self.expires), "aud": "appstoreconnect-v1"},
                           self.key, algorithm="ES256", headers={"kid": self.key_id, "typ": "JWT"})
        self.session.headers["Authorization"] = f"Bearer {token}"

    def call(self, method: str, path: str, ok_conflict: bool = False, **kwargs) -> dict:
        self._auth()
        for attempt in range(4):
            r = self.session.request(method, path if path.startswith("http") else API + path, timeout=120, **kwargs)
            if r.status_code < 500 and r.status_code != 429:
                break
            time.sleep(15 * (attempt + 1))
        if ok_conflict and r.status_code == 409:
            print(f"  skipped ({r.json().get('errors', [{}])[0].get('detail', 'conflict')})")
            return {}
        if not r.ok:
            raise SystemExit(f"{method} {path} -> {r.status_code}: {r.text}")
        return r.json() if r.content else {}

    def upload(self, method: str, url: str, headers: dict, data: bytes) -> None:
        """One part of a file, to a signed URL that takes no token."""
        for attempt in range(4):
            r = requests.request(method, url, headers=headers, data=data, timeout=300)
            if r.status_code < 500 and r.status_code != 429:
                break
            time.sleep(10 * (attempt + 1))
        if not r.ok:
            raise SystemExit(f"upload -> {r.status_code}: {r.text}")


# An update needs its "What's New" in every language of the page. The notes come from the commits, in English.
WHATS_NEW = {"zh-Hans": "改进功能，修复问题。", "zh-Hant": "改善功能，修正問題。"}


def state(version: dict) -> str:
    a = version["attributes"]
    return a.get("appVersionState") or a.get("appStoreState") or ""


PACK_LIVE = {"ACCEPTED", "PROCESSING_FOR_DISTRIBUTION", "READY_FOR_DISTRIBUTION"}


def pack_to_submit(asc, app: str, name: str) -> str | None:
    """The version of asset pack `name` that has to be reviewed with the app, or None when its newest one is approved."""
    packs = asc.call("GET", f"/apps/{app}/backgroundAssets", params={"filter[assetPackIdentifier]": name})["data"]
    packs = [p for p in packs if not p["attributes"].get("archived")]
    if not packs:
        raise SystemExit(f"asset pack {name} is not on App Store Connect; the app would have to download it")
    answer = asc.call("GET", f"/backgroundAssets/{packs[0]['id']}/versions",
                      params={"filter[state]": "COMPLETE", "include": "appStoreRelease", "limit": 200})
    if not answer["data"]:
        raise SystemExit(f"asset pack {name} has no processed version")
    newest = max(answer["data"], key=lambda v: int(v["attributes"]["version"]))
    release = (newest["relationships"].get("appStoreRelease") or {}).get("data") or {}
    states = {r["id"]: r["attributes"]["state"] for r in answer.get("included", [])}
    where = states.get(release.get("id"), "PREPARE_FOR_SUBMISSION")
    print(f"asset pack {name} version {newest['attributes']['version']}: {where}")
    return None if where in PACK_LIVE else newest["id"]


def add_items(asc, submission: str, wanted: list[tuple[str, str, str]]) -> None:
    """Puts what is not in the submission yet into it: (relationship, resource type, id)."""
    items = asc.call("GET", f"/reviewSubmissions/{submission}/items",
                     params={"include": "appStoreVersion,backgroundAssetVersion"})["data"]
    there = {(kind, data["id"]) for i in items if i["attributes"].get("state") != "REMOVED"
             for kind in ("appStoreVersion", "backgroundAssetVersion")
             if (data := (i.get("relationships", {}).get(kind) or {}).get("data"))}
    for kind, resource, id_ in wanted:
        if (kind, id_) not in there:
            asc.call("POST", "/reviewSubmissionItems", json={"data": {"type": "reviewSubmissionItems", "relationships": {
                "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": submission}},
                kind: {"data": {"type": resource, "id": id_}}}}})


def main() -> None:
    bundle_id, version_string, build_number, notes_file = sys.argv[1:5]
    notes = open(notes_file, encoding="utf-8").read().strip()[:4000]
    asc = Client()
    app = asc.call("GET", "/apps", params={"filter[bundleId]": bundle_id})["data"][0]["id"]

    # 1. The processed build.
    deadline = time.time() + 90 * 60
    while True:
        builds = asc.call("GET", "/builds", params={
            "filter[app]": app, "filter[version]": build_number,
            "filter[preReleaseVersion.version]": version_string, "limit": 1})["data"]
        processing = builds[0]["attributes"]["processingState"] if builds else "NOT_FOUND"
        if processing == "VALID":
            build = builds[0]["id"]
            break
        if processing in ("FAILED", "INVALID"):
            raise SystemExit(f"build {version_string} ({build_number}) is {processing}")
        if time.time() > deadline:
            raise SystemExit(f"build {version_string} ({build_number}) still {processing} after 90 minutes")
        print(f"build {version_string} ({build_number}): {processing}; waiting")
        time.sleep(60)
    print(f"build {version_string} ({build_number}) processed")

    # 2. The version in progress.
    versions = asc.call("GET", f"/apps/{app}/appStoreVersions", params={"filter[platform]": "IOS", "limit": 20})["data"]
    current = next((v for v in versions if state(v) in EDITABLE | QUEUED | BUSY), None)
    if current and state(current) in BUSY:
        print(f"::notice::version {current['attributes']['versionString']} is {state(current)}; "
              f"build {version_string} ({build_number}) is uploaded and the next release will submit it")
        return
    if current and state(current) in QUEUED:
        print(f"taking version {current['attributes']['versionString']} out of the review queue")
        for s in asc.call("GET", "/reviewSubmissions", params={
                "filter[app]": app, "filter[platform]": "IOS",
                "filter[state]": "WAITING_FOR_REVIEW,READY_FOR_REVIEW,UNRESOLVED_ISSUES"})["data"]:
            asc.call("PATCH", f"/reviewSubmissions/{s['id']}",
                     json={"data": {"type": "reviewSubmissions", "id": s["id"], "attributes": {"canceled": True}}})
        for _ in range(30):
            current = asc.call("GET", f"/appStoreVersions/{current['id']}")["data"]
            if state(current) in EDITABLE:
                break
            time.sleep(20)
        else:
            raise SystemExit(f"version still {state(current)} after cancelling its review")

    # 3. Version string, release type, build, notes.
    attributes = {"versionString": version_string, "releaseType": "AFTER_APPROVAL"}
    if current:
        version = current["id"]
        asc.call("PATCH", f"/appStoreVersions/{version}",
                 json={"data": {"type": "appStoreVersions", "id": version, "attributes": attributes}})
    else:
        version = asc.call("POST", "/appStoreVersions", json={"data": {
            "type": "appStoreVersions", "attributes": {"platform": "IOS", **attributes},
            "relationships": {"app": {"data": {"type": "apps", "id": app}}}}})["data"]["id"]
    asc.call("PATCH", f"/appStoreVersions/{version}/relationships/build", json={"data": {"type": "builds", "id": build}})
    print(f"version {version_string} has build {build_number}")
    for loc in asc.call("GET", f"/appStoreVersions/{version}/appStoreVersionLocalizations")["data"]:
        # Not accepted on an app's first version, which has nothing to compare against.
        asc.call("PATCH", f"/appStoreVersionLocalizations/{loc['id']}", ok_conflict=True, json={"data": {
            "type": "appStoreVersionLocalizations", "id": loc["id"],
            "attributes": {"whatsNew": WHATS_NEW.get(loc["attributes"]["locale"], notes)}}})

    # 4. Screenshots and search banner.
    store_images.sync_app_store(asc, app, version)

    # 5. Submit.
    packs = [p for name in os.environ.get("ASSET_PACKS", "").split() if (p := pack_to_submit(asc, app, name))]
    open_submissions = asc.call("GET", "/reviewSubmissions", params={
        "filter[app]": app, "filter[platform]": "IOS", "filter[state]": "READY_FOR_REVIEW"})["data"]
    if open_submissions:
        submission = open_submissions[0]["id"]
    else:
        submission = asc.call("POST", "/reviewSubmissions", json={"data": {
            "type": "reviewSubmissions", "attributes": {"platform": "IOS"},
            "relationships": {"app": {"data": {"type": "apps", "id": app}}}}})["data"]["id"]
    add_items(asc, submission, [("appStoreVersion", "appStoreVersions", version)]
              + [("backgroundAssetVersion", "backgroundAssetVersions", p) for p in packs])
    asc.call("PATCH", f"/reviewSubmissions/{submission}",
             json={"data": {"type": "reviewSubmissions", "id": submission, "attributes": {"submitted": True}}})
    print(f"version {version_string} ({build_number}) submitted for review; released automatically once approved")


if __name__ == "__main__":
    main()
