#!/usr/bin/env python3
"""Makes the media files that PipelineInstrumentedTest reads from `files/test_media/`.

Usage:  python3 scripts/make_test_media.py <output folder>
Needs:  pip install pillow numpy opencv-python-headless   (ffmpeg is optional, for clip_h264.mp4)

The two source photos are the Ultralytics sample images (bus.jpg, zidane.jpg). They are downloaded
when they are not already in the output folder as `src_bus.jpg` and `src_zidane.jpg`.
"""
import os
import shutil
import subprocess
import sys
import urllib.request

import cv2
import numpy as np
from PIL import Image

SOURCES = {
    "src_bus.jpg": "https://ultralytics.com/images/bus.jpg",
    "src_zidane.jpg": "https://ultralytics.com/images/zidane.jpg",
}


def main(out: str) -> None:
    os.makedirs(out, exist_ok=True)
    for name, url in SOURCES.items():
        path = os.path.join(out, name)
        if not os.path.exists(path):
            print("downloading", url)
            urllib.request.urlretrieve(url, path)

    bus = Image.open(os.path.join(out, "src_bus.jpg")).convert("RGB")
    zidane = Image.open(os.path.join(out, "src_zidane.jpg")).convert("RGB")

    bus.save(f"{out}/bus.jpg", quality=92)
    bus.save(f"{out}/bus.png")
    bus.save(f"{out}/bus.webp", quality=90)
    zidane.save(f"{out}/zidane.jpg", quality=92)

    # EXIF orientation 6: a viewer must turn the stored pixels 90 degrees clockwise.
    # So the stored image is the upright one turned 90 degrees counter-clockwise.
    exif6 = Image.Exif()
    exif6[0x0112] = 6
    bus.transpose(Image.ROTATE_90).save(f"{out}/bus_exif6.jpg", quality=92, exif=exif6)

    # EXIF orientation 3: stored upside down.
    exif3 = Image.Exif()
    exif3[0x0112] = 3
    bus.transpose(Image.ROTATE_180).save(f"{out}/bus_exif3.jpg", quality=92, exif=exif3)

    # A 64-megapixel photo (6936 x 9248), the size of a Pixel 8a full-resolution shot.
    bus.resize((6936, 9248), Image.BILINEAR).save(f"{out}/bus_64mp.jpg", quality=85)

    # Not an image at all.
    with open(f"{out}/broken.jpg", "wb") as f:
        f.write(b"this is not a jpeg")

    # 4-second MPEG-4 clip, 10 fps: 2 s of the bus, then 2 s of the two men.
    writer = cv2.VideoWriter(f"{out}/clip.mp4", cv2.VideoWriter_fourcc(*"mp4v"), 10, (640, 480))
    a = np.array(bus.resize((640, 480)))[:, :, ::-1]
    b = np.array(zidane.resize((640, 480)))[:, :, ::-1]
    for i in range(40):
        writer.write(np.ascontiguousarray(a if i < 20 else b))
    writer.release()

    # 6-second H.264 clip, 10 fps: 3 s of the bus, then 3 s of the two men.
    if shutil.which("ffmpeg"):
        subprocess.run(
            [
                "ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
                "-loop", "1", "-t", "3", "-i", f"{out}/bus.jpg",
                "-loop", "1", "-t", "3", "-i", f"{out}/zidane.jpg",
                "-filter_complex",
                "[0:v]scale=640:480,setsar=1[a];[1:v]scale=640:480,setsar=1[b];[a][b]concat=n=2:v=1[v]",
                "-map", "[v]", "-r", "10", "-c:v", "libx264", "-pix_fmt", "yuv420p",
                f"{out}/clip_h264.mp4",
            ],
            check=True,
        )
    else:
        print("ffmpeg not found: clip_h264.mp4 was not made")

    for name in sorted(os.listdir(out)):
        if not name.startswith("src_"):
            print(f"{os.path.getsize(os.path.join(out, name)):>10,}  {name}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
