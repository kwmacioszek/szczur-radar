#!/bin/bash
H=/private/tmp/claude-501/s/863729892937/scratchpad/hold; C=$(head -1 $H/container.txt)
FILE=$1; R=$2
PREP=$(awk -v r="$R" '$0 ~ "^PREPARE "r" " {print}' $FILE)
[ -z "$PREP" ] && { echo "-"; exit; }
EXE=$(awk -v r="$R" '$0 ~ "^-- EXECUTE "r" " {sub(/^-- /,""); sub(/;$/,""); print}' $FILE)
OUT=$({ echo "$PREP"; echo "$EXE;"; } | docker exec -i $C psql -U test -d test -q -At -f - 2>&1)
echo "$(echo "$OUT" | head -1 | cut -d'|' -f1,2) $(echo "$OUT" | md5 | cut -c1-8)"
