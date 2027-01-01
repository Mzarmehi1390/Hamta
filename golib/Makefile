#!/usr/bin/env bash
# Makefile for building golib.aar via gomobile
#
# Prerequisites:
#   - Go 1.25+ installed
#   - Android SDK/NDK configured
#   - gomobile installed: go install golang.org/x/mobile/cmd/gomobile@latest
#   - gomobile init:      gomobile init
#
# Usage:
#   make aar          — build golib.aar for Android
#   make clean        — remove build artifacts
#   make test         — run unit tests
#   make lint         — run golangci-lint

.PHONY: all aar clean test lint tidy

MODULE := github.com/example/p2pchat/golib
AAR_OUTPUT := golib.aar
GOMOBILE := $(shell go env GOPATH)/bin/gomobile

# Android targets (arm64 only to match the original AAR)
ANDROID_TARGET := android/arm64

all: aar

# Install / update gomobile
setup:
	go install golang.org/x/mobile/cmd/gomobile@latest
	go install golang.org/x/mobile/cmd/gobind@latest
	$(GOMOBILE) init

# Build the AAR
aar: tidy
	$(GOMOBILE) bind \
		-target $(ANDROID_TARGET) \
		-androidapi 24 \
		-o $(AAR_OUTPUT) \
		-javapkg go.golib \
		./golib
	@echo "Built $(AAR_OUTPUT)"

# Run tests
test:
	go test -v -race ./golib/...

# Tidy modules
tidy:
	go mod tidy

# Lint
lint:
	golangci-lint run ./golib/...

# Clean build artifacts
clean:
	rm -f $(AAR_OUTPUT) golib-sources.jar
	rm -rf build/
