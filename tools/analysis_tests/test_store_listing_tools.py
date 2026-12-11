"""Tests for the store listing tools' text handling (no network)."""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import publish_app_store_listing as app_store  # noqa: E402
import publish_play_listing as play  # noqa: E402


class FindReleaseTest(unittest.TestCase):
    def test_play_default_name_with_version_code(self):
        releases = [{"name": "2.6 (280)", "status": "completed"}]
        self.assertEqual(play.find_release(releases, "2.6"), releases[0])

    def test_plain_name(self):
        releases = [{"name": "2.7", "status": "draft"}]
        self.assertEqual(play.find_release(releases, "2.7"), releases[0])

    def test_other_versions_do_not_match(self):
        releases = [{"name": "2.60 (900)", "status": "draft"}, {"name": "12.6 (5)", "status": "draft"}]
        self.assertIsNone(play.find_release(releases, "2.6"))

    def test_draft_wins(self):
        sent = {"name": "2.7 (300)", "status": "inProgress"}
        draft = {"name": "2.7 (310)", "status": "draft"}
        self.assertEqual(play.find_release([sent, draft], "2.7"), draft)

    def test_none_when_empty(self):
        self.assertIsNone(play.find_release([], "2.6"))


class ListingTextTest(unittest.TestCase):
    def test_app_store_header_languages(self):
        self.assertEqual(app_store.languages_in("English (Australia, Canada, U.K., U.S.)"),
                         ["English (Australia)", "English (Canada)", "English (U.K.)", "English (U.S.)"])
        self.assertEqual(app_store.languages_in("French, French (Canada)"), ["French", "French (Canada)"])

    def test_app_store_files_parse_within_limits(self):
        wanted = app_store.wanted_texts("2.6")
        self.assertIn("en-AU", wanted)
        self.assertTrue(all("description" in fields for fields in wanted.values()))

    def test_play_listing_parses_within_limits(self):
        wanted = play.read_listing()
        play.check_limits(wanted, play.read_release_notes("2.6"))
        self.assertEqual(wanted["en-US"]["title"], "Med Herb Lens")
        self.assertIn("vi", wanted)


if __name__ == "__main__":
    unittest.main()
