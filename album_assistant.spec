# -*- mode: python ; coding: utf-8 -*-
"""
PyInstaller spec file for AI Album Assistant
Bundles the FastAPI backend with the React frontend
"""

import os

block_cipher = None

# Resolve paths relative to this spec file location
SPEC_DIR = os.path.dirname(os.path.abspath(SPEC))
BACKEND_DIR = os.path.join(SPEC_DIR, 'backend')
FRONTEND_DIST = os.path.join(SPEC_DIR, 'dist')  # Vite output

a = Analysis(
    [os.path.join(BACKEND_DIR, 'run_server.py')],
    pathex=[BACKEND_DIR],
    binaries=[],
    datas=[
        # Bundle frontend dist files
        (FRONTEND_DIST, 'frontend_dist'),
    ],
    hiddenimports=[
        'uvicorn',
        'uvicorn.logging',
        'uvicorn.loops',
        'uvicorn.loops.auto',
        'uvicorn.protocols',
        'uvicorn.protocols.http',
        'uvicorn.protocols.http.auto',
        'uvicorn.protocols.websockets',
        'uvicorn.protocols.websockets.auto',
        'uvicorn.lifespan',
        'uvicorn.lifespan.on',
        'fastapi',
        'starlette',
        'httptools',
        'websockets',
        'watchfiles',
        'sqlalchemy',
        'sqlalchemy.sql.default_comparator',
        'aiohttp',
        'httpx',
        'PIL',
        'PIL.Image',
        'openai',
        'pydantic',
        'pydantic_settings',
        # Backend modules
        'main',
        'config',
        'routers',
        'routers.alist',
        'routers.tasks',
        'routers.results',
        'routers.config',
        'routers.local',
        'services',
        'services.task_manager',
        'services.ai_client',
        'schemas',
        'models',
        'utils_db',
    ],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[],
    win_no_prefer_redirects=False,
    win_private_assemblies=False,
    cipher=block_cipher,
    noarchive=False,
)

pyz = PYZ(a.pure, a.zipped_data, cipher=block_cipher)

exe = EXE(
    pyz,
    a.scripts,
    a.binaries,
    a.zipfiles,
    a.datas,
    [],
    name='AlbumAssistant',
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=True,
    upx_exclude=[],
    runtime_tmpdir=None,
    console=True,  # Set to False for no console window
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon=None,
)
