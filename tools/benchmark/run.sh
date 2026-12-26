#!/bin/sh
set -eu

caller=$PWD
CDPATH='' cd -P "$(dirname "$0")"
if [ ! -r target/benchmark.jar ] || [ ! -d target/lib ]; then
    echo 'Build from the repository root first:' >&2
    echo '  mvn clean install && mvn -f tools/benchmark/pom.xml clean verify' >&2
    exit 2
fi

# Rebuild argv without splitting paths containing spaces. Input paths belong
# to the caller, while relative report paths belong to the benchmark workspace.
previous=
auto_output=yes
for arg do
    shift
    case "$arg" in
        --help)
            java -jar target/benchmark.jar --help
            echo 'run.sh defaults to tools/benchmark/results/<unique-run>/summary.csv.'
            echo 'Relative --output paths start under tools/benchmark/results/.'
            exit 0
            ;;
        --output) auto_output=no ;;
        --*|/*|'') ;;
        *)
            case "$previous" in
                --file|--dir) arg="$caller/$arg" ;;
                --output) arg="results/$arg" ;;
            esac
            ;;
    esac
    set -- "$@" "$arg"
    previous=$arg
done

if [ "$auto_output" = yes ]; then
    mkdir -p results
    suite=$(mktemp -d "results/$(date +%Y%m%d-%H%M%S)-XXXXXX")
    set -- "$@" --output "$suite/summary.csv"
fi
exec java -jar target/benchmark.jar "$@"
