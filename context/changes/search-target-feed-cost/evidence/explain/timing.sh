#!/bin/bash
# usage: timing.sh <file> <route> <mode>  -> median and max of 10 runs after 3 warm-ups (ms) + rows signature
H=/private/tmp/claude-501/s/863729892937/scratchpad/hold; C=$(head -1 $H/container.txt)
FILE=$1; R=$2; MODE=$3
PREP=$(awk -v r="$R" '$0 ~ "^PREPARE "r" " {print}' $FILE)
[ -z "$PREP" ] && { echo "-"; exit; }
EXE=$(awk -v r="$R" '$0 ~ "^-- EXECUTE "r" " {sub(/^-- /,""); sub(/;$/,""); print}' $FILE)
OUT=$({ echo "SET statement_timeout = 20000; SET plan_cache_mode = force_${MODE}_plan; $4"; echo "$PREP"; echo '\o /dev/null'; for i in 1 2 3; do echo "$EXE;"; done; echo '\timing on'; for i in $(seq 10); do echo "$EXE;"; done; echo '\timing off'; echo '\o'; echo "SELECT md5(string_agg(coalesce(id::text,'-')||investment||all_posts, ',' ORDER BY ord)) FROM (SELECT row_number() over () ord, * FROM ($(echo "$EXE" | sed 's/^EXECUTE //') ) x) y;" ; } | docker exec -i $C psql -U test -d test -q -At -f - 2>&1)
echo "$OUT" | grep '^Time:' | awk '{print $2}' | sort -n | awk '{a[NR]=$1} END {printf "%.1f (max %.1f)", (a[5]+a[6])/2, a[NR]}'
