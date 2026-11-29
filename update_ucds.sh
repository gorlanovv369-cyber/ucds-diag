#!/data/data/com.termux/files/usr/bin/bash
DIR="UCDS_APK"
mkdir -p "$DIR"
NUM=$(( $(ls -1 "$DIR" 2>/dev/null | grep -E '^[0-9]+$' | sort -n | tail -n 1) + 1 ))
RUN_ID=$(gh run list -L 1 --json databaseId -q '.[0].databaseId')

until gh run download "$RUN_ID" -n UCDS_Diag_APK -D "$DIR/$NUM"; do
  echo "Таймаут Azure, повтор через 3 сек..."
  sleep 3
done

cp "$DIR/$NUM"/*.apk ~/storage/downloads/UCDS_"$NUM".apk
echo "Готово! Версия #$NUM сохранена в $DIR/$NUM и скопирована в Загрузки как UCDS_${NUM}.apk"
