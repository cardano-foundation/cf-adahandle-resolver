#!/usr/bin/env bash
# Regenerates the GraalVM reachability metadata for the native image by tracing the app on the
# JVM (in AOT mode, as the native image runs it) with the native-image agent:
#   1. API only (H2, indexer off), hitting every endpoint;
#   2. a short mainnet sync (H2), covering yaci networking, block parsing and the handle processor.
# Both run on H2. PostgreSQL, rollbacks, later eras and other networks are not traced here: trace them by running the
# AOT-processed jar with -Dspring.aot.enabled=true -agentlib:native-image-agent=config-output-dir=<dir> against them, and
# merge the result the same way.
# The trace is merged into the existing file: entries are added, none are removed, because a short trace does not
# reach every code path (other eras, other networks) that earlier traces recorded. Types that no longer exist are
# ignored by native-image.
#
# Run with JAVA_HOME pointing at GraalVM for JDK 25, from the repository root:
#   .github/scripts/native-trace-metadata.sh [sync-seconds]
#
# Then rebuild (./mvnw -Pnative -DskipTests native:compile) and run the smoke tests.

set -euo pipefail

SYNC_SECONDS="${1:-180}"
PORT=19097
OUT=src/main/resources/META-INF/native-image/org.cardanofoundation/cf-adahandle-resolver
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

"$JAVA_HOME/bin/java" -version 2>&1 | grep -q GraalVM || { echo "JAVA_HOME must be GraalVM" >&2; exit 1; }

# The AOT-processed jar only; the native compile is not needed for tracing.
./mvnw -B -q -Pnative -DskipTests -DskipNativeBuild=true clean package
JAR=$(ls target/cf-adahandle-resolver-*.jar | grep -v original | head -1)
mkdir -p "$WORK/agent"

trace() {
  "$JAVA_HOME/bin/java" -Dspring.aot.enabled=true \
    -agentlib:native-image-agent=config-merge-dir="$WORK/agent" -jar "$JAR" > "$WORK/$1.log" 2>&1 &
  PID=$!
  for _ in $(seq 1 120); do
    curl -sf -o /dev/null "http://localhost:$PORT/apidocs" && return 0
    kill -0 $PID 2>/dev/null || { cat "$WORK/$1.log" >&2; return 1; }
    sleep 1
  done
  return 1
}

stop() {
  kill $PID
  wait $PID 2>/dev/null || true
}

echo "[trace] API"
SPRING_ACTIVE_PROFILES=mainnet,h2,disable-indexer DB_URL=jdbc:h2:mem:trace PORT=$PORT trace api
for path in /apidocs /apidocs.yaml /apidocs/swagger-config /swagger-ui.html /swagger-ui/index.html \
    /swagger-ui/swagger-initializer.js /swagger-ui/swagger-ui-bundle.js \
    '/api/v1/addresses/by-ada-handle/$nobody' /api/v1/ada-handles/by-stake-address/stake1nobody \
    /api/v1/ada-handles/by-payment-address/addr1nobody /api/v1/sync/status /api/v1/genesis /nonexistent \
    /actuator/health /actuator/health/liveness /actuator/health/readiness /actuator/health/startup /actuator/info \
    /actuator/metrics /actuator/metrics/jvm.memory.used /actuator/prometheus; do
  curl -sL -o /dev/null "http://localhost:$PORT$path"
done
stop

echo "[trace] mainnet sync for ${SYNC_SECONDS}s"
SPRING_ACTIVE_PROFILES=mainnet,h2 DB_URL="jdbc:h2:$WORK/db" PORT=$PORT trace sync
sleep "$SYNC_SECONDS"
curl -s "http://localhost:$PORT/api/v1/sync/status"; echo
stop

mkdir -p "$OUT"
python3 - "$WORK/agent/reachability-metadata.json" "$OUT/reachability-metadata.json" <<'EOF'
import json, sys

def drop(entry):
    # Hibernate deliberately keeps its ByteBuddy BytecodeProvider out of native images (it would
    # define classes at runtime) and falls back to its no-op provider; the JVM trace sees it anyway.
    text = json.dumps(entry)
    return 'org.hibernate.bytecode' in text and ('bytebuddy' in text.lower() or 'META-INF/services' in text)

def key(entry):
    return json.dumps({k: v for k, v in entry.items() if k not in ('methods', 'fields')}, sort_keys=True)

traced = json.load(open(sys.argv[1]))
try:
    metadata = json.load(open(sys.argv[2]))
except FileNotFoundError:
    metadata = {}
# Merge: keep the existing entries in their order, add the traced methods and fields to them, append new entries.
for name, entries in traced.items():
    if not isinstance(entries, list):
        metadata.setdefault(name, entries)
        continue
    existing = metadata.setdefault(name, [])
    by_key = {key(e): e for e in existing}
    for entry in entries:
        if drop(entry):
            continue
        current = by_key.get(key(entry))
        if current is None:
            existing.append(entry)
            by_key[key(entry)] = entry
            continue
        for member in ('methods', 'fields'):
            if member not in entry:
                continue
            have = {json.dumps(m, sort_keys=True) for m in current.get(member, [])}
            current.setdefault(member, []).extend(
                m for m in entry[member] if json.dumps(m, sort_keys=True) not in have)
with open(sys.argv[2], 'w') as f:
    json.dump(metadata, f, indent=2, sort_keys=True)
    f.write('\n')
print({k: len(v) for k, v in metadata.items() if isinstance(v, list)})
EOF
echo "[trace] wrote $OUT/reachability-metadata.json"
