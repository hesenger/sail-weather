"""Fills the App Store page in every language: texts from store/texts, pictures from store/screenshots.

Usage: python3 store/publish.py [--dry-run] [--texts-only]
Needs a key of the App Store Connect API (App Manager role):
  ASC_KEY_ID, ASC_ISSUER_ID and the file ~/.appstoreconnect/private_keys/AuthKey_<ASC_KEY_ID>.p8
It never sends the app for review. Pictures of a language are replaced as a whole.
"""
import base64
import hashlib
import json
import os
import pathlib
import sys
import time
import urllib.error
import urllib.request

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, utils

API = "https://api.appstoreconnect.apple.com"
BUNDLE = "io.simplestcode.sailweather"
LOCALES = {"en": "en-US", "pt-BR": "pt-BR", "es": "es-ES"}
DISPLAYS = {"iphone-large": "APP_IPHONE_67", "iphone-medium": "APP_IPHONE_61", "ipad-13": "APP_IPAD_PRO_3GEN_129"}
root = pathlib.Path(__file__).resolve().parent


def token():
    key_id = os.environ["ASC_KEY_ID"]
    path = pathlib.Path.home() / f".appstoreconnect/private_keys/AuthKey_{key_id}.p8"
    key = serialization.load_pem_private_key(path.read_bytes(), None)
    encode = lambda data: base64.urlsafe_b64encode(data).rstrip(b"=")
    now = int(time.time())
    claims = {"iss": os.environ["ASC_ISSUER_ID"], "iat": now, "exp": now + 900, "aud": "appstoreconnect-v1"}
    body = b".".join(encode(json.dumps(part).encode()) for part in ({"alg": "ES256", "kid": key_id, "typ": "JWT"}, claims))
    r, s = utils.decode_dss_signature(key.sign(body, ec.ECDSA(hashes.SHA256())))
    return (body + b"." + encode(r.to_bytes(32, "big") + s.to_bytes(32, "big"))).decode()


def call(method, path, data=None):
    request = urllib.request.Request(API + path, method=method, data=json.dumps({"data": data}).encode() if data else None,
                                     headers={"Authorization": f"Bearer {call.token}", "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            body = response.read()
    except urllib.error.HTTPError as error:
        sys.exit(f"{method} {path}: {error.code} {error.read().decode()[:800]}")
    return json.loads(body)["data"] if body else None


def text(language, field):
    return (root / "texts" / language / f"{field}.txt").read_text().strip()


def localize(kind, parent_kind, parent, listing, locale, attributes):
    """Updates the language if it exists, or creates it. Returns its id."""
    found = next((item for item in listing if item["attributes"]["locale"] == locale), None)
    if found:
        return call("PATCH", f"/v1/{kind}/{found['id']}", {"type": kind, "id": found["id"], "attributes": attributes})["id"]
    return call("POST", f"/v1/{kind}", {"type": kind, "attributes": {"locale": locale, **attributes},
                                        "relationships": {parent_kind[0]: {"data": {"type": parent_kind[1], "id": parent}}}})["id"]


def upload(set_id, path):
    content = path.read_bytes()
    shot = call("POST", "/v1/appScreenshots", {"type": "appScreenshots", "attributes": {"fileName": path.name, "fileSize": len(content)},
                "relationships": {"appScreenshotSet": {"data": {"type": "appScreenshotSets", "id": set_id}}}})
    for part in shot["attributes"]["uploadOperations"]:
        urllib.request.urlopen(urllib.request.Request(
            part["url"], method=part["method"], data=content[part["offset"]:part["offset"] + part["length"]],
            headers={header["name"]: header["value"] for header in part["requestHeaders"]}), timeout=120).close()
    call("PATCH", f"/v1/appScreenshots/{shot['id']}", {"type": "appScreenshots", "id": shot["id"], "attributes": {
        "uploaded": True, "sourceFileChecksum": hashlib.md5(content).hexdigest()}})
    return shot["id"]


def main():
    pictures = {language: {folder: sorted((root / "screenshots" / language / folder).glob("*.png")) for folder in DISPLAYS} for language in LOCALES}
    for language in LOCALES:
        for field in ("name", "subtitle", "privacy_url", "description", "keywords", "promotional_text", "support_url", "marketing_url"):
            assert text(language, field), f"{language}/{field} is empty"
        assert all(pictures[language].values()), f"{language} has no pictures"
        print(LOCALES[language], {folder: len(files) for folder, files in pictures[language].items()})
    if "--dry-run" in sys.argv:
        return
    call.token = token()
    app = call("GET", f"/v1/apps?filter[bundleId]={BUNDLE}")[0]["id"]
    version = next(v for v in call("GET", f"/v1/apps/{app}/appStoreVersions?filter[platform]=IOS")
                   if v["attributes"]["appStoreState"] in ("PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED"))["id"]
    info = next(i for i in call("GET", f"/v1/apps/{app}/appInfos") if i["attributes"]["appStoreState"] != "READY_FOR_SALE")["id"]
    names = call("GET", f"/v1/appInfos/{info}/appInfoLocalizations?limit=50")
    pages = call("GET", f"/v1/appStoreVersions/{version}/appStoreVersionLocalizations?limit=50")
    for language, locale in LOCALES.items():
        localize("appInfoLocalizations", ("appInfo", "appInfos"), info, names, locale,
                 {"name": text(language, "name"), "subtitle": text(language, "subtitle"), "privacyPolicyUrl": text(language, "privacy_url")})
        # Creating the language of the name also creates the one of the page.
        pages = call("GET", f"/v1/appStoreVersions/{version}/appStoreVersionLocalizations?limit=50")
        page = localize("appStoreVersionLocalizations", ("appStoreVersion", "appStoreVersions"), version, pages, locale,
                        {"description": text(language, "description"), "keywords": text(language, "keywords"),
                         "promotionalText": text(language, "promotional_text"), "supportUrl": text(language, "support_url"),
                         "marketingUrl": text(language, "marketing_url")})
        print(locale, "texts ok")
        if "--texts-only" in sys.argv:
            continue
        sets = {s["attributes"]["screenshotDisplayType"]: s["id"] for s in call("GET", f"/v1/appStoreVersionLocalizations/{page}/appScreenshotSets")}
        for folder, display in DISPLAYS.items():
            if display in sets:
                call("DELETE", f"/v1/appScreenshotSets/{sets[display]}")
            new = call("POST", "/v1/appScreenshotSets", {"type": "appScreenshotSets", "attributes": {"screenshotDisplayType": display},
                       "relationships": {"appStoreVersionLocalization": {"data": {"type": "appStoreVersionLocalizations", "id": page}}}})["id"]
            ids = [upload(new, path) for path in pictures[language][folder]]
            for shot in ids:
                for _ in range(30):
                    state = call("GET", f"/v1/appScreenshots/{shot}")["attributes"]["assetDeliveryState"]
                    if state["state"] in ("COMPLETE", "FAILED"):
                        break
                    time.sleep(2)
                if state["state"] != "COMPLETE":
                    sys.exit(f"{locale} {folder}: {state}")
            print(locale, folder, len(ids), "pictures ok")


main()
