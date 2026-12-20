# Stage 1: Build
FROM golang:1.25-alpine AS build
WORKDIR /app
COPY go.mod *.go ./
RUN go vet ./... && go test ./...
RUN CGO_ENABLED=0 go build -o fake-gateway .

# Stage 2: Run
FROM scratch
COPY --from=build /app/fake-gateway /fake-gateway
USER 65534
EXPOSE 8088
ENTRYPOINT ["/fake-gateway"]
