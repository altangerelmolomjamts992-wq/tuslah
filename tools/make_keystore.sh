#!/usr/bin/env bash
# Нэг удаа ажиллуулж гарын үсгийн түлхүүр үүсгээд, гарсан утгуудыг
# GitHub → Settings → Secrets and variables → Actions хэсэгт хадгална.
# Ингэснээр шинэ хувилбар хуучнаа устгалгүйгээр шинэчлэгдэнэ.
set -euo pipefail
PASS=$(openssl rand -hex 16)
keytool -genkeypair -v -keystore tuslah.jks -alias tuslah -keyalg RSA -keysize 2048 \
  -validity 10000 -storepass "$PASS" -keypass "$PASS" -dname "CN=Tuslah"
echo
echo "SIGNING_KEYSTORE_BASE64 ="; base64 -w0 tuslah.jks; echo
echo "SIGNING_STORE_PASSWORD = $PASS"
echo "SIGNING_KEY_ALIAS      = tuslah"
echo "SIGNING_KEY_PASSWORD   = $PASS"
echo
echo "tuslah.jks файлыг аюулгүй газар хадгалаарай (git-д бүү оруул)."
