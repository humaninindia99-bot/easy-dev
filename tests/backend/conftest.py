import os, sys
from pathlib import Path
os.environ.setdefault("EASYDEV_SECRET_KEY", "test-secret-key-for-pytest-only")
sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "backend"))
import pytest
from fastapi.testclient import TestClient
from app.main import create_app

@pytest.fixture()
def client(tmp_path):
    app = create_app(str(tmp_path / "test.db"))
    with TestClient(app) as c:
        c.app_ref = app
        yield c
