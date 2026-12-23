import tempfile
import unittest
from pathlib import Path

from vexe import core
from vexe.issuer import Issuer
from vexe.verifier import OfflineVerifier


class CrlTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="vexe_crl_"))
        self.a = Issuer(core.ALG_ES256, data_dir=self.tmp / "a")
        self.b = Issuer(core.ALG_ES256, data_dir=self.tmp / "b")
        self.trust = {i.key.kid: i.key.public for i in (self.a, self.b)}
        self.db = self.tmp / "gate.db"
        self.v = self.gate()

    def gate(self):
        return OfflineVerifier(self.trust, db_path=self.db)

    def tearDown(self):
        self.v.db.close()

    def test_high_version_of_one_issuer_does_not_block_another(self):
        t = self.b.issue("XM", "29B1-111.11")
        self.assertTrue(self.v.load_crl(core.make_crl([], 99, self.a.key)))
        self.assertTrue(self.v.load_crl(core.make_crl([t["tid"]], 1, self.b.key)))
        self.assertEqual(self.v.verify(t["token"]).code, "REVOKED")

    def test_issuer_cannot_revoke_tickets_of_another(self):
        t = self.b.issue("XM", "29B1-222.22")
        self.v.load_crl(core.make_crl([t["tid"]], 5, self.a.key))
        self.assertEqual(self.v.verify(t["token"]).code, "OK")

    def test_old_crl_rejected_even_after_restart(self):
        t = self.a.issue("XM", "29B1-333.33")
        self.v.load_crl(core.make_crl([t["tid"]], 7, self.a.key))
        self.v.db.close()
        self.v = self.gate()
        self.assertFalse(self.v.load_crl(core.make_crl([], 6, self.a.key)))
        self.assertEqual(self.v.verify(t["token"]).code, "REVOKED")


if __name__ == "__main__":
    unittest.main()
