# Robolectric on SDK 37 needs Java 21+: prefer Android Studio's JBR (Java 25), then the shell's JAVA_HOME.
JBR := /Applications/Android Studio.app/Contents/jbr/Contents/Home
JAVA_HOME := $(shell if [ -x "$(JBR)/bin/java" ]; then echo "$(JBR)"; else echo "$${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"; fi)
export JAVA_HOME

.PHONY: check emu install apk release publish releases test androidtest replay benchmark battery

check:            ## Verify the toolchain (JDK, SDK, Gradle)
	@echo "JAVA_HOME=$(JAVA_HOME)"
	@"$(JAVA_HOME)/bin/java" -version 2>&1 | head -2
	@./gradlew --version | sed -n '1,12p'
	@echo "SDK: $$ANDROID_HOME $$ANDROID_SDK_ROOT"

emu:              ## Boot the shared emulator if it isn't running
	$(HOME)/workspace/kit/scripts/emu boot

install:          ## Debug build installed on the emulator (no version bump)
	./gradlew :app:installDebug -PnoBump

apk:              ## Debug APK
	./gradlew :app:assembleDebug -PnoBump

release:          ## Signed release APK (bumps version.properties)
	./gradlew :app:assembleRelease

test:             ## JVM + Robolectric tests (engine, replay, data layer, ingestion, place clustering, search)
	./gradlew :engine:test :eval:test testDebugUnitTest -PnoBump

replay:           ## Replay CLI on an exported database: make replay DB=augur.db [HOLDOUT=7d] [ZONE=Asia/Kolkata]
	./gradlew :eval:run -q --args="--db $(DB) --holdout $(or $(HOLDOUT),7d)$(if $(ZONE), --zone $(ZONE))"

androidtest:      ## Instrumented tests on the emulator (SQLCipher encryption)
	./gradlew :core:data:connectedDebugAndroidTest -PnoBump

benchmark:        ## Macrobenchmark (cold start, return home, ranker) on the connected device. Augur must be onboarded; the APKs stay installed
	@# Build at the installed versionCode: a lower one is refused as a downgrade, and Gradle still reports success.
	VERSION_CODE=$$(adb shell dumpsys package com.muthukumar.augur | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1) \
	VERSION_NAME=benchmark ./gradlew :benchmark:connectedBenchmarkAndroidTest -PnoBump -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
	@grep -h -o 'tests="[0-9]*" failures="[0-9]*"' benchmark/build/outputs/androidTest-results/connected/benchmark/*.xml

battery:          ## Battery check on the connected device after a normal day: wakelocks, background location, jobs. BUGREPORT=1 also saves a bugreport for Battery Historian
	python3 tools/battery_check.py$(if $(BUGREPORT), --bugreport)

publish:          ## Publishing is a push to main: CI builds, signs and makes a GitHub Release for Parcel
	@echo "Publish by pushing to main: .github/workflows/release-apk.yml builds, signs and releases it; Parcel installs it."
	@echo "First time: follow the publish-apk skill (workflow + 4 RELEASE_* secrets). Check with: make releases"
	@exit 1

releases:         ## Latest release runs and the newest GitHub Release
	gh run list --workflow release-apk.yml --limit 3
	gh release view --json tagName,publishedAt,assets -q '{tag: .tagName, at: .publishedAt, assets: [.assets[].name]}'
