package com.deniz.xagentcv

/** Facts shown on the About screen. The version itself is read from PackageManager at run time. */
object AppInfo {
    const val NAME = "xAgent CV"
    const val RELEASE_DATE = "December 6, 2026"
    const val DEVELOPER = "Deniz K. Acikbas"

    /**
     * The developer's website, opened from the About screen.
     * This is the one place to change it (the README footer and the GitHub repo homepage repeat it).
     */
    const val WEBSITE_URL = "https://denizkarya1999.github.io"

    const val DESCRIPTION =
        "An on-device robot-vision agent. A fast detector finds the objects in view, and a small " +
            "vision-language model looks at the image and the detector text and picks one action for the robot. " +
            "Everything runs on the phone: no image leaves the device."
    const val MODELS = "YOLO26n (object detection) and SmolVLM2-256M (vision-language model)"
    const val OPTIMIZED_FOR = "Optimized for Google Pixel 8a"
    const val DISCLAIMER = "A personal project. Not an official University of Michigan app."
}
