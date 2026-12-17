#!/bin/bash
# usage: explain.sh <routes-file> <route> <mode custom|generic> [extra sql]
H=/private/tmp/claude-501/s/863729892937/scratchpad/hold; C=$(head -1 $H/container.txt)
FILE=$1; R=$2; MODE=$3
PREP=$(awk -v r="$R" '$0 ~ "^PREPARE "r" " {print}' $FILE)
EXE=$(awk -v r="$R" '$0 ~ "^-- EXECUTE "r" " {sub(/^-- /,""); sub(/;$/,""); print}' $FILE)
{ echo "SET plan_cache_mode = force_${MODE}_plan;"; echo "$4"; echo "$PREP"; echo '\o /dev/null'; for i in 1 2 3; do echo "$EXE;"; done; echo '\o'; echo "EXPLAIN (ANALYZE, BUFFERS) $EXE;"; } | docker exec -i $C psql -U test -d test -q -f - 2>&1
