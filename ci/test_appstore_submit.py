import importlib.util
import pathlib
import sys
import types
import unittest

HERE = pathlib.Path(__file__).parent
sys.path.insert(0, str(HERE))
for name in ("jwt", "requests"):   # installed by uv for the release only
    sys.modules.setdefault(name, types.ModuleType(name))
spec = importlib.util.spec_from_file_location("appstore_submit", HERE / "appstore-submit.py")
submit = importlib.util.module_from_spec(spec)
spec.loader.exec_module(submit)


class Fake:
    def __init__(self, versions=(), items=(), packs=1):
        self.versions, self.items, self.packs, self.posted = versions, items, packs, []

    def call(self, method, path, **kwargs):
        if method == "POST":
            self.posted.append(kwargs["json"]["data"]["relationships"])
            return {}
        if path.endswith("/backgroundAssets"):
            return {"data": [{"id": "P", "attributes": {"archived": False}}] * self.packs}
        if path.endswith("/items"):
            return {"data": list(self.items)}
        return {"data": [{"id": f"v{n}", "attributes": {"version": str(n)},
                          "relationships": {"appStoreRelease": {"data": {"id": f"r{n}"}}}} for n, _ in self.versions],
                "included": [{"id": f"r{n}", "attributes": {"state": s}} for n, s in self.versions]}


class AssetPacks(unittest.TestCase):
    def test_newest_version_goes_along_until_it_is_approved(self):
        self.assertEqual("v1", submit.pack_to_submit(Fake([(1, "PREPARE_FOR_SUBMISSION")]), "A", "book-voice"))
        self.assertIsNone(submit.pack_to_submit(Fake([(1, "READY_FOR_DISTRIBUTION")]), "A", "book-voice"))
        live = [(9, "READY_FOR_DISTRIBUTION"), (10, "REJECTED")]
        self.assertEqual("v10", submit.pack_to_submit(Fake(live), "A", "book-voice"))

    def test_a_missing_pack_stops_the_release(self):
        for asc in (Fake(packs=0), Fake()):
            with self.assertRaises(SystemExit):
                submit.pack_to_submit(asc, "A", "book-voice")

    def test_only_what_is_missing_is_added(self):
        there = {"attributes": {"state": "READY_FOR_REVIEW"}, "relationships": {"appStoreVersion": {"data": {"id": "app"}}}}
        asc = Fake(items=[there])
        submit.add_items(asc, "S", [("appStoreVersion", "appStoreVersions", "app"), ("backgroundAssetVersion", "backgroundAssetVersions", "v1")])
        self.assertEqual([{"type": "backgroundAssetVersions", "id": "v1"}], [p["backgroundAssetVersion"]["data"] for p in asc.posted])


if __name__ == "__main__":
    unittest.main()
