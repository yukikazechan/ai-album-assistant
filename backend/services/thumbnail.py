
import os
import hashlib
import time
from PIL import Image, ImageOps
from typing import Optional

# Allow loading large images (prevent DecompressionBombError)
Image.MAX_IMAGE_PIXELS = None

# Setup cache directory
# Setup cache directory
try:
    from backend.config import settings
except ImportError:
    try:
        from config import settings
    except ImportError:
        import sys
        sys.path.append(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
        from config import settings

CACHE_DIR = os.path.join(settings.APP_DATA_DIR, "thumbnails")

if not os.path.exists(CACHE_DIR):
    os.makedirs(CACHE_DIR, exist_ok=True)

def _get_cache_dir():
    """Get the thumbnail cache directory path."""
    return CACHE_DIR


def get_thumbnail_path(original_path: str, size: int = 200) -> Optional[str]:
    """
    Get path to cached thumbnail. Generate if missing or outdated.
    Returns path to thumbnail file, or None if generation failed.
    """
    if not os.path.exists(original_path):
        return None

    try:
        # Generate stable cache filename based on path and size
        # We also include file size/mtime in hash? 
        # Simpler: Hash path + size. Check mtime.
        path_hash = hashlib.md5(original_path.encode('utf-8', errors='ignore')).hexdigest()
        thumb_filename = f"{path_hash}_{size}.webp"
        thumb_path = os.path.join(CACHE_DIR, thumb_filename)

        # Check existing cache
        if os.path.exists(thumb_path):
            orig_stat = os.stat(original_path)
            thumb_stat = os.stat(thumb_path)
            
            # If thumb is newer than original, return it
            if thumb_stat.st_mtime >= orig_stat.st_mtime:
                # print(f"[Thumbnail] Cache HIT for {original_path}") 
                return thumb_path
            else:
                print(f"[Thumbnail] Cache STALE for {original_path}")

        print(f"[Thumbnail] Generating for {original_path}")
        # Generate new thumbnail
        # Custom Open logic to support AVIF/JXL
        img = None
        avif_imported = False
        jxl_imported = False
        try:
            import pillow_avif # Force register AVIF plugin
            avif_imported = True
            print(f"[Thumbnail] pillow_avif imported successfully")
        except ImportError as e:
            print(f"[Thumbnail] pillow_avif import failed: {e}")
        
        try:
            import pillow_jxl_plugin # Force register JXL plugin
            jxl_imported = True
            print(f"[Thumbnail] pillow_jxl_plugin imported successfully")
        except ImportError as e:
            print(f"[Thumbnail] pillow_jxl_plugin import failed: {e}")

        try:
            # 1. Try Standard Pillow Open
            print(f"[Thumbnail] Attempting PIL.Image.open for {original_path}")
            img = Image.open(original_path)
            img.load() # Force load to catch any deferred errors
            print(f"[Thumbnail] PIL.Image.open succeeded, mode={img.mode}, size={img.size}")
        except Exception as pil_err:
            print(f"[Thumbnail] PIL.Image.open failed: {pil_err}")
            # 2. Fallback to imagecodecs (for JXL, HEIC, stubborn AVIF)
            try:
                import imagecodecs
                import numpy as np
                print(f"[Thumbnail] Attempting imagecodecs.imread for {original_path}")
                # Read as numpy array
                arr = imagecodecs.imread(original_path)
                # Convert to PIL
                img = Image.fromarray(arr)
                print(f"[Thumbnail] imagecodecs succeeded, shape={arr.shape}")
            except ImportError:
                print(f"[Thumbnail] imagecodecs not installed, cannot handle special format: {original_path}")
                raise pil_err
            except Exception as codec_err:
                print(f"[Thumbnail] imagecodecs failed for {original_path}: {codec_err}")
                raise pil_err

        # Process Image
        if img:
            try:
                # Auto-orient based on EXIF
                img = ImageOps.exif_transpose(img)
                
                # Convert to RGB if needed
                if img.mode in ("RGBA", "P", "LA"):
                    img = img.convert("RGB")
                elif img.mode != "RGB":
                    img = img.convert("RGB")
                
                # Create thumbnail (preserving aspect ratio)
                img.thumbnail((size, size), Image.Resampling.LANCZOS)
                
                # Save
                img.save(thumb_path, "WEBP", quality=80)
                print(f"[Thumbnail] Saved WEBP to {thumb_path}")
            finally:
                if hasattr(img, 'close'):
                    img.close()
            
        return thumb_path

    except Exception as e:
        print(f"[Thumbnail] Error generating for {original_path}: {e}")
        # On error, fallback to original? Or None (let client handle)
        return None
