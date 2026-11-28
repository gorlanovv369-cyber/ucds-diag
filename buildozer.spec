[app]
title = UCDS Diag
package.name = ucdsdiag
package.domain = org.ford
source.dir = .
source.include_exts = py,png,jpg,kv,atlas,xml
version = 0.1

requirements = python3,kivy,usb4a,charset-normalizer==3.3.2
orientation = portrait
fullscreen = 0

android.permissions = INTERNET
android.features = android.hardware.usb.host
android.api = 33
android.minapi = 24
android.ndk = 25b
android.archs = arm64-v8a
android.accept_sdk_license = True
p4a.branch = release-2024.01.21

[buildozer]
log_level = 2
warn_on_root = 1
