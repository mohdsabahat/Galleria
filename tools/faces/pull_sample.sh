#!/bin/bash
# Pull N random JPEGs from the phone's DCIM/Pictures into <dest>/ (local only). usage: pull_sample.sh <dest> [N]
export MSYS_NO_PATHCONV=1
dest=$1; n=${2:-500}; mkdir -p "$dest"
adb shell "content query --uri content://media/external/images/media --projection _data:mime_type" | tr -d '\r' \
  | grep image/jpeg | sed -E 's/^Row: [0-9]+ _data=(.*), mime_type=image\/jpeg$/\1/' \
  | grep -E "^/storage/emulated/0/(DCIM|Pictures)/" | grep -viE "screenshot|/\." | shuf -n "$n" > "$dest/sample.txt"
i=0; while read -r f; do i=$((i+1)); adb pull "$f" "$dest/$(printf %03d $i).jpg" >/dev/null 2>&1; done < "$dest/sample.txt"
