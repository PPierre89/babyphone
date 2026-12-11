# syntax=docker/dockerfile:1
# Étape de compilation, exécutée sur l'architecture du runner et compilée en croisé
# pour chaque cible (amd64, arm64) : bien plus rapide que l'émulation QEMU.
FROM --platform=$BUILDPLATFORM golang:1.26-alpine AS build
ARG TARGETOS
ARG TARGETARCH
ARG VERSION=dev
WORKDIR /src
COPY go.mod go.sum ./
RUN --mount=type=cache,target=/go/pkg/mod go mod download
COPY *.go ./
# Pages de l'administration, embarquées dans le binaire (go:embed).
COPY admin ./admin
RUN --mount=type=cache,target=/go/pkg/mod --mount=type=cache,target=/root/.cache/go-build \
    CGO_ENABLED=0 GOOS=$TARGETOS GOARCH=$TARGETARCH \
    go build -trimpath -ldflags="-s -w -X main.version=${VERSION}" -o /out/signaling .
# Dossier des données, créé ici car l'image finale n'a pas de shell.
RUN mkdir -p /out/data

# Image finale : distroless, sans shell ni gestionnaire de paquets, utilisateur non root.
FROM gcr.io/distroless/static-debian12:nonroot
ARG VERSION=dev
LABEL org.opencontainers.image.title="babyphone-signaling" \
      org.opencontainers.image.description="Serveur du babyphone pour NAS : signalisation, HTTPS automatique, relais TURN" \
      org.opencontainers.image.source="https://github.com/PPierre89/babyphone" \
      org.opencontainers.image.version="${VERSION}"
COPY --from=build /out/signaling /signaling
# Le volume nommé hérite de ce propriétaire au premier lancement : le service peut y écrire sans être root.
COPY --from=build --chown=65532:65532 /out/data /data
USER nonroot:nonroot
# 8443 : HTTPS (rediriger le port 443 de la box ici) ; 3478 et 49160-49200 UDP : relais 4G ;
# 8081 : administration (HTTPS auto-signé, réseau local uniquement) ;
# 8080 : HTTP en clair, pour la sonde de santé ou un proxy inverse.
EXPOSE 8080 8081 8443 3478/udp 49160-49200/udp
HEALTHCHECK --interval=30s --timeout=3s --retries=3 CMD ["/signaling", "-healthcheck"]
ENTRYPOINT ["/signaling"]
