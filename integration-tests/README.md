# MinIO integration tests

Use Docker Compose v2.20+ to try the viewer against a disposable S3-compatible
store. Run these commands from the repository root. The normal viewer build
does not start containers or run this module.

## Start the sample store

```sh
docker compose -f integration-tests/docker/minio/compose.yaml up -d
docker compose -f integration-tests/docker/minio/compose.yaml logs seed
```

On first start, Compose builds the services from Alpine 3.23 and installs
MinIO and its client from the Alpine community repository. No Quay login
is required. Use `up -d --build` to rebuild after Dockerfile changes.

The seed container waits for MinIO to become ready, creates the bucket and
copies [orders-nested.parquet](../docs/samples/orders-nested.parquet).
Wait for the copy to finish. The seed container should exit with code 0.
Running the setup again refreshes the sample.

Open **File → Open Remote → S3-Compatible Storage…** in a build containing #116.

| Setting | Value |
| --- | --- |
| Endpoint | `http://127.0.0.1:19047` |
| Region | `us-east-1` |
| Use path-style access | Checked |
| Access key | `bdf-local-test` |
| Secret key | `bdf-local-only` |
| Bucket | `bdf-samples` |
| Object key | `daily/orders-nested.parquet` |

Expect 24 rows, 7 columns and first order ID `71001`. Use the same credentials
for the [web console](http://127.0.0.1:19048). Both ports bind to loopback.
These public test credentials are for disposable data only. To change the
password, export `BDF_MINIO_PASSWORD` before startup and run Maven in the same shell.

## Run the automated test

With JDK 17 and Maven installed, build the viewer and run Failsafe.

```sh
mvn -DskipTests -Dmaven.jar.forceCreation=true install
mvn -f integration-tests/pom.xml verify
```

Repeat the first command after viewer changes. It rebuilds the application JAR
before shading so the test uses current classes. The module uses the same
shaded artifact as the benchmark. Failsafe runs during `verify`.

`MinioIT` reads the sample uploaded by the seed container through the viewer's
S3 reader. It compares the downloaded bytes with the original file and checks
that the viewer reads 7 columns, 24 rows and first order ID `71001`.
The test only removes its local download. It leaves the bucket and object untouched.

## Stop the store

```sh
docker compose -f integration-tests/docker/minio/compose.yaml down
```

The named volume persists. Add `--volumes` to the command to discard all
data in this test store, including any files uploaded manually.
