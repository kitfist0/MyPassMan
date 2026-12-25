# Builds the Bitwarden test exports in this folder independently of the app's code: hashlib/hmac
# for the keys, openssl for AES-256-CBC. Usage: python3 generate.py <this folder>
import base64, hashlib, hmac, json, os, subprocess, sys

out = sys.argv[1]
plain = {
    "encrypted": False,
    "folders": [
        {"id": "3c5f0a52-1b7e-4c4e-9d55-0f1d3c2a9b10", "name": "Banki PL"},
        {"id": "7e1d2c3b-4a59-4f6e-8d7c-6b5a4f3e2d1c", "name": "Work/Projects"},
    ],
    "items": [
        {"id": "11111111-2222-4333-8444-555555555555", "folderId": "7e1d2c3b-4a59-4f6e-8d7c-6b5a4f3e2d1c",
         "type": 1, "name": "GitHub", "notes": "personal account", "favorite": False,
         "fields": [{"name": "Recovery", "value": "abcd-efgh", "type": 1, "linkedId": None},
                    {"name": "Username link", "value": None, "type": 3, "linkedId": 100}],
         "login": {"uris": [{"match": None, "uri": "https://github.com/login"}, {"match": None, "uri": "https://gist.github.com"}],
                   "username": "anna-dev", "password": "s3cret pass ", "totp": "JBSWY3DPEHPK3PXP"},
         "creationDate": "2024-03-01T10:00:00.000Z", "revisionDate": "2025-06-15T08:30:45.123Z"},
        {"id": "22222222-2222-4333-8444-555555555555", "folderId": None, "type": 2, "name": "Router",
         "notes": "admin / admin\nsecond line", "secureNote": {"type": 0},
         "creationDate": "2024-03-01T10:00:00.000Z", "revisionDate": "2024-03-01T10:00:00.000Z"},
        {"id": "33333333-2222-4333-8444-555555555555", "folderId": "3c5f0a52-1b7e-4c4e-9d55-0f1d3c2a9b10",
         "type": 3, "name": "PKO BP Visa", "notes": None,
         "card": {"cardholderName": "ANNA NOWAK", "brand": "Visa", "number": "4111 1111 1111 1111",
                  "expMonth": "5", "expYear": "2028", "code": "123"},
         "creationDate": "2024-03-01T10:00:00.000Z", "revisionDate": "2024-03-01T10:00:00.000Z"},
        {"id": "44444444-2222-4333-8444-555555555555", "folderId": None, "type": 4, "name": "Passport",
         "notes": "renew in 2030",
         "identity": {"title": "Ms", "firstName": "Anna", "middleName": None, "lastName": "Nowak",
                      "address1": "ul. Marszałkowska 1", "address2": None, "address3": None, "city": "Warszawa",
                      "state": None, "postalCode": "00-001", "country": "Poland", "company": "Acme",
                      "email": "anna@example.com", "phone": "+48 600 000 000", "ssn": None, "username": None,
                      "passportNumber": "EA1234567", "licenseNumber": "DL-998"},
         "creationDate": "2024-03-01T10:00:00.000Z", "revisionDate": "2024-03-01T10:00:00.000Z"},
        {"id": "55555555-2222-4333-8444-555555555555", "folderId": None, "type": 5, "name": "Server key",
         "notes": None,
         "sshKey": {"privateKey": "-----BEGIN OPENSSH PRIVATE KEY-----\nAAAA\n-----END OPENSSH PRIVATE KEY-----",
                    "publicKey": "ssh-ed25519 AAAA anna@laptop", "keyFingerprint": "SHA256:abc"},
         "creationDate": "2024-03-01T10:00:00.000Z", "revisionDate": "2024-03-01T10:00:00.000Z"},
        {"id": "66666666-2222-4333-8444-555555555555", "folderId": None, "type": 9, "name": "Some future type",
         "creationDate": "2024-03-01T10:00:00.000Z", "revisionDate": "2024-03-01T10:00:00.000Z"},
    ],
}
plain_json = json.dumps(plain, indent=2, ensure_ascii=False)
open(os.path.join(out, "plain.json"), "w").write(plain_json)

def aes_cbc(key, iv, data):
    return subprocess.run(["openssl", "enc", "-aes-256-cbc", "-K", key.hex(), "-iv", iv.hex()],
                          input=data, capture_output=True, check=True).stdout

def enc_string(enc_key, mac_key, data, iv):
    ct = aes_cbc(enc_key, iv, data)
    mac = hmac.new(mac_key, iv + ct, hashlib.sha256).digest()
    b = lambda x: base64.b64encode(x).decode()
    return f"2.{b(iv)}|{b(ct)}|{b(mac)}"

password = "Zażółć-gęślą-2026"
salt = "Oy0xcgVRzxQ+9NpB5GLehw=="
iterations = 5000
master = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt.encode("utf-8"), iterations, 32)
enc_key = hmac.new(master, b"enc\x01", hashlib.sha256).digest()
mac_key = hmac.new(master, b"mac\x01", hashlib.sha256).digest()
protected = {
    "encrypted": True, "passwordProtected": True, "salt": salt, "kdfType": 0, "kdfIterations": iterations,
    "kdfMemory": None, "kdfParallelism": None,
    "encKeyValidation_DO_NOT_EDIT": enc_string(enc_key, mac_key, b"some-guid-like-value", bytes(range(16))),
    "data": enc_string(enc_key, mac_key, plain_json.encode("utf-8"), bytes(range(16, 32))),
}
open(os.path.join(out, "password-protected-pbkdf2.json"), "w").write(json.dumps(protected, indent=2))
restricted = {"encrypted": True, "encKeyValidation_DO_NOT_EDIT": "2.AAAA|BBBB|CCCC", "folders": [], "items": []}
open(os.path.join(out, "account-restricted.json"), "w").write(json.dumps(restricted, indent=2))
print("password:", password)
