from __future__ import annotations
import base64, hashlib, logging, os
from cryptography.fernet import Fernet, InvalidToken

log = logging.getLogger("easydev.crypto")

def _fernet() -> Fernet:
    raw = os.environ.get("EASYDEV_SECRET_KEY", "")
    if not raw:
        log.warning("EASYDEV_SECRET_KEY not set; using INSECURE dev fallback. Set it in production.")
        raw = "easy-dev-dev-only-change-me"
    try:
        return Fernet(raw.encode())
    except Exception:
        # Accept any passphrase: derive a stable Fernet key from it.
        return Fernet(base64.urlsafe_b64encode(hashlib.sha256(raw.encode()).digest()))

def encrypt(plaintext: str | None) -> str | None:
    if plaintext is None or plaintext == "":
        return None
    return _fernet().encrypt(plaintext.encode()).decode()

def decrypt(ciphertext: str | None) -> str | None:
    if not ciphertext:
        return None
    try:
        return _fernet().decrypt(ciphertext.encode()).decode()
    except InvalidToken:
        log.error("Failed to decrypt a stored secret (wrong EASYDEV_SECRET_KEY?)")
        return None
