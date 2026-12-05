#!/usr/bin/env python3
"""Revokes the Apple Development certificate this CI run created, after the upload.

Cloud signing (xcodebuild -allowProvisioningUpdates with the App Store Connect key) signs the
archive with a development certificate. A hosted runner starts with an empty keychain, so Xcode
creates a new one every release, and its private key is gone when the runner is. Left alone they
pile up until Apple refuses to create more ("Your account has reached the maximum number of
certificates"), which stopped the 2.6 iOS release.

Only certificates whose private key is in this runner's keychain are revoked, matched by serial
number, so your own Mac's certificate and the cloud-managed distribution certificate are never
touched. The App Store build is signed with the distribution certificate, so revoking the
development one afterwards changes nothing for it.

Environment: ASC_KEY_ID, ASC_ISSUER_ID and ASC_KEY_PATH (the .p8). Standard library and the
openssl and security command-line tools only, as on the hosted Mac.
"""

import base64
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request

API = "https://api.appstoreconnect.apple.com/v1"
DEV_TYPES = "DEVELOPMENT,IOS_DEVELOPMENT"


def b64url(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def der_to_raw(der, size=32):
    """An ECDSA signature from openssl (DER SEQUENCE of r and s) as JWS wants it: r || s."""
    if der[0] != 0x30:
        raise ValueError("not a DER sequence")
    i = 2 if der[1] < 0x80 else 2 + (der[1] & 0x7F)
    out = b""
    for _ in range(2):
        if der[i] != 0x02:
            raise ValueError("not a DER integer")
        n = der[i + 1]
        value = der[i + 2:i + 2 + n].lstrip(b"\x00")
        out += value.rjust(size, b"\x00")
        i += 2 + n
    return out


def token(key_id, issuer_id, key_path):
    header = {"alg": "ES256", "kid": key_id, "typ": "JWT"}
    now = int(time.time())
    claims = {"iss": issuer_id, "iat": now, "exp": now + 600, "aud": "appstoreconnect-v1"}
    signing_input = f"{b64url(json.dumps(header).encode())}.{b64url(json.dumps(claims).encode())}"
    der = subprocess.run(["openssl", "dgst", "-sha256", "-sign", key_path],
                         input=signing_input.encode(), capture_output=True, check=True).stdout
    return f"{signing_input}.{b64url(der_to_raw(der))}"


def normalise_serial(serial):
    """Serial numbers compare as hex without separators or leading zeros, in upper case."""
    return re.sub(r"[^0-9A-Fa-f]", "", serial).lstrip("0").upper()


def keychain_dev_serials():
    """Serials of the Apple Development certificates whose private key is in this keychain."""
    identities = subprocess.run(["security", "find-identity", "-v", "-p", "codesigning"],
                                capture_output=True, text=True, check=True).stdout
    serials = set()
    for sha1, name in re.findall(r'\)\s+([0-9A-F]{40})\s+"([^"]+)"', identities):
        if not name.startswith(("Apple Development", "iPhone Developer")):
            continue
        pem = subprocess.run(["security", "find-certificate", "-a", "-Z", "-p", "-c", name],
                             capture_output=True, text=True, check=True).stdout
        # find-certificate -Z prints each certificate's SHA-1 before its PEM; keep the match
        for block_sha1, block in re.findall(r"SHA-1 hash: ([0-9A-F]{40})\n(-----BEGIN CERTIFICATE-----.*?-----END CERTIFICATE-----)", pem, re.S):
            if block_sha1 != sha1:
                continue
            serial = subprocess.run(["openssl", "x509", "-noout", "-serial"], input=block,
                                    capture_output=True, text=True, check=True).stdout
            serials.add(normalise_serial(serial.split("=", 1)[1]))
    return serials


def api(method, path, jwt):
    request = urllib.request.Request(API + path, method=method,
                                     headers={"Authorization": f"Bearer {jwt}"})
    with urllib.request.urlopen(request, timeout=60) as response:
        body = response.read()
        return json.loads(body) if body else None


def main():
    serials = keychain_dev_serials()
    if not serials:
        print("No Apple Development certificate in this keychain: nothing to revoke")
        return 0
    jwt = token(os.environ["ASC_KEY_ID"], os.environ["ASC_ISSUER_ID"], os.environ["ASC_KEY_PATH"])
    listing = api("GET", f"/certificates?filter[certificateType]={DEV_TYPES}"
                         "&fields[certificates]=serialNumber,name,expirationDate&limit=200", jwt)
    failed = False
    for certificate in listing["data"]:
        attributes = certificate["attributes"]
        if normalise_serial(attributes["serialNumber"]) not in serials:
            continue
        try:
            api("DELETE", f"/certificates/{certificate['id']}", jwt)
            print(f"Revoked {attributes['name']} (expires {attributes['expirationDate'][:10]}), created by this run")
        except urllib.error.HTTPError as error:
            failed = True
            print(f"::warning::Could not revoke {attributes['name']}: HTTP {error.code} {error.read()[:300]!r}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
