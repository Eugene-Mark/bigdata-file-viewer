FROM alpine:3.23

# Alpine packages the MinIO client as mcli. Allow packaging revisions.
RUN apk add --no-cache curl 'minio~0.20251015.172955' 'minio-client~0.20250813.083541' \
    && minio --version && mcli --version

ENTRYPOINT ["minio"]
