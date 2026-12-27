# /// script
# requires-python = ">=3.11"
# dependencies = ["google-auth>=2.30", "requests>=2.32"]
# ///
"""Uploads a release bundle to Google Play and rolls it out to the production track, or another one, in one edit.

    PLAY_SERVICE_ACCOUNT_JSON=<json> uv run ci/play-upload.py <package> <aab> <notes file> [track]

The service account needs the "Release to production" permission on the app in Play Console.
Play reviews the release before it reaches users; the edit is committed so that happens without
anyone opening Play Console. The same edit puts the screenshots and feature graphic of store/images/
on the listing (store_images.py), for the production track only: testers see the same listing. When the app uses managed publishing, the release waits there until
it is published by hand (Play refuses to send such an edit for review automatically; the script
then commits it without sending it).
"""
import json
import os
import sys
import time

import requests
from google.auth.transport.requests import Request
from google.oauth2 import service_account

import store_images

API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
UPLOAD = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications"


def main() -> None:
    package, aab, notes_file = sys.argv[1:4]
    track = sys.argv[4] if len(sys.argv) > 4 else "production"
    info = json.loads(os.environ["PLAY_SERVICE_ACCOUNT_JSON"])
    creds = service_account.Credentials.from_service_account_info(
        info, scopes=["https://www.googleapis.com/auth/androidpublisher"])
    creds.refresh(Request())
    session = requests.Session()
    session.headers["Authorization"] = f"Bearer {creds.token}"

    def call(method: str, url: str, **kwargs) -> dict:
        for attempt in range(4):
            r = session.request(method, url, timeout=600, **kwargs)
            if r.status_code < 500:
                break
            time.sleep(10 * (attempt + 1))
        if not r.ok:
            raise SystemExit(f"{method} {url.split('?')[0]} -> {r.status_code}: {r.text}")
        return r.json() if r.content else {}

    edit = call("POST", f"{API}/{package}/edits")["id"]
    print(f"edit {edit}")
    with open(aab, "rb") as f:
        bundle = call("POST", f"{UPLOAD}/{package}/edits/{edit}/bundles?uploadType=media",
                      data=f, headers={"Content-Type": "application/octet-stream"})
    code = bundle["versionCode"]
    print(f"uploaded versionCode {code} ({bundle.get('sha256', '')})")
    notes = open(notes_file, encoding="utf-8").read().strip()[:500]
    call("PUT", f"{API}/{package}/edits/{edit}/tracks/{track}", json={
        "track": track,
        "releases": [{
            "versionCodes": [str(code)],
            "status": "completed",
            "releaseNotes": [{"language": "en-US", "text": notes}],
        }],
    })
    if track == "production":
        store_images.sync_play(call, f"{API}/{package}/edits/{edit}", f"{UPLOAD}/{package}/edits/{edit}")
    r = session.post(f"{API}/{package}/edits/{edit}:commit", timeout=600)
    if not r.ok and "changesNotSentForReview" in r.text:
        print("managed publishing: committing without sending for review")
        call("POST", f"{API}/{package}/edits/{edit}:commit?changesNotSentForReview=true")
    elif not r.ok:
        raise SystemExit(f"commit -> {r.status_code}: {r.text}")
    print(f"versionCode {code} released to the {track} track")


if __name__ == "__main__":
    main()
