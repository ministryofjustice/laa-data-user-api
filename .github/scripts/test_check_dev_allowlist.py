import contextlib
import io
import json
import subprocess
import unittest
from unittest.mock import patch

import check_dev_allowlist


def ingress_with_allowlist(value):
    return json.dumps({"metadata": {"annotations": {check_dev_allowlist.ANNOTATION: value}}})


class CheckDevAllowlistTest(unittest.TestCase):
    def run_main(self, args, ingress):
        result = subprocess.CompletedProcess(args=[], returncode=0, stdout=ingress, stderr="")
        output = io.StringIO()
        errors = io.StringIO()
        with patch("sys.argv", ["check_dev_allowlist.py", *args]), \
                patch("check_dev_allowlist.subprocess.run", return_value=result) as kubectl, \
                contextlib.redirect_stdout(output), contextlib.redirect_stderr(errors):
            status = check_dev_allowlist.main()
        return status, output.getvalue(), errors.getvalue(), kubectl

    def test_allowed_and_denied_addresses_including_ipv6(self):
        ingress = ingress_with_allowlist("192.0.2.0/24, 2001:db8::/32, 198.51.100.1")
        for address, expected in (("192.0.2.23", 0), ("2001:db8::1", 0),
                                  ("198.51.100.1", 0), ("192.0.3.1", 1)):
            with self.subTest(address=address):
                status, _, _, kubectl = self.run_main([address], ingress)
                self.assertEqual(status, expected)
                kubectl.assert_called_once()

    def test_invalid_ip_does_not_query_kubernetes(self):
        status, _, error, kubectl = self.run_main(["not-an-ip"], "{}")
        self.assertEqual(status, 2)
        self.assertIn("Error:", error)
        kubectl.assert_not_called()

    def test_missing_empty_or_invalid_allowlist_is_an_error(self):
        for ingress in ("{}", ingress_with_allowlist(""), ingress_with_allowlist("192.0.2.0/24,broken")):
            with self.subTest(ingress=ingress):
                status, _, error, _ = self.run_main(["192.0.2.1"], ingress)
                self.assertEqual(status, 2)
                self.assertIn("Error:", error)

    def test_kubectl_failure_is_reported(self):
        error = subprocess.CalledProcessError(1, ["kubectl"], stderr="access denied")
        with patch("sys.argv", ["check_dev_allowlist.py", "192.0.2.1"]), \
                patch("check_dev_allowlist.subprocess.run", side_effect=error), \
                contextlib.redirect_stderr(io.StringIO()) as output:
            self.assertEqual(check_dev_allowlist.main(), 2)
        self.assertIn("access denied", output.getvalue())

    def test_prompts_for_address(self):
        with patch("builtins.input", return_value="192.0.2.23"):
            status, _, _, _ = self.run_main([], ingress_with_allowlist("192.0.2.0/24"))
        self.assertEqual(status, 0)


if __name__ == "__main__":
    unittest.main()
