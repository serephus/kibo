{
  description = "Kibo: offline Shuangpin input method with custom layouts";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
    flake-utils.url = "github:numtide/flake-utils";
    nixit = {
      url = "github:serephus/nixit";
      inputs.nixpkgs.follows = "nixpkgs";
      inputs.flake-utils.follows = "flake-utils";
    };
  };

  outputs =
    {
      nixpkgs,
      flake-utils,
      nixit,
      ...
    }:
    let
      systems = [
        "x86_64-linux"
        "aarch64-linux"
      ];
    in
    {
      githubRepositories.kibo = nixit.lib.githubRepository {
        owner = "serephus";
        name = "kibo";

        description = "Kibo: offline Shuangpin input method with custom layouts";
        homepage = "homepage";
        topics = [
          "android"
          "kotlin"
          "jetpack-compose"
          "gradle"
          "input-method"
          "shuangpin"
          "keyboard"
        ];
        visibility = "public";

        features = {
          wiki.enable = false;
          issues.enable = true;
          projects.enable = false;
          discussions.enable = false;
        };

        is_template = false;
        is_archived = false;

        pull = {
          merge.enable = true;
          squash.enable = false;
          rebase.enable = false;
          auto_merge = true;
          delete_branch_on_merge = true;
          update_branch = true;
        };

        actions = {
          enable = true;
          policy = "all";
          default_token_permissions = "read";
          allow_pr_approval = false;
        };

        rulesets = {
          default = {
            enforcement = "active";
            conditions.ref_name.include = [ "~DEFAULT_BRANCH" ];
            rules = [
              { type = "deletion"; }
              { type = "non_fast_forward"; }
            ];
          };
          pr = {
            enforcement = "active";
            conditions.ref_name.include = [ "~DEFAULT_BRANCH" ];
            rules = [
              {
                type = "required_status_checks";
                parameters = {
                  do_not_enforce_on_create = true;
                  strict_required_status_checks_policy = true;
                  required_status_checks = [
                    { context = "anastome"; integration_id = 6070591; }
                  ];
                };
              }
            ];
          };
        };
      };
    }
    // flake-utils.lib.eachSystem systems (
      system:
      let
        pkgs = import nixpkgs {
          inherit system;
          config = {
            allowUnfree = true;
            android_sdk.accept_license = true;
          };
        };

        lib = pkgs.lib;

        jdk = pkgs.jdk21;
        gradle = pkgs.gradle_9;

        buildToolsVersion = "37.0.0";

        appId = "dev.serephus.kibo";
        activity = "${appId}/.MainActivity";

        # Gradle's APK/AAB outputs, relative to the project root.
        debugApk = "app/build/outputs/apk/debug/app-debug.apk";
        releaseApk = "app/build/outputs/apk/release/app-release.apk";
        releaseAab = "app/build/outputs/bundle/release/app-release.aab";

        # Keep these in sync with gradle/libs.versions.toml.
        androidComposition =
          extra:
          pkgs.androidenv.composeAndroidPackages (
            {
              platformVersions = [ "37.1" ];
              buildToolsVersions = [ buildToolsVersion ];
              includeCmake = false;
              includeNDK = false;
              includeSources = false;
            }
            // extra
          );

        sdk = androidComposition { };
        emulatorSdk = androidComposition {
          includeEmulator = true;
          includeSystemImages = true;
          systemImageTypes = [ "google_apis_playstore" ];
          abiVersions = [ "x86_64" ];
        };

        androidHome = composition: "${composition.androidsdk}/libexec/android-sdk";

        mkAndroidShell =
          {
            name,
            composition,
            extraPackages ? [ ],
          }:
          pkgs.mkShell {
            inherit name;

            packages = [
              jdk
              gradle
              composition.androidsdk
            ]
            ++ extraPackages;

            JAVA_HOME = jdk.home;
            ANDROID_HOME = androidHome composition;
            ANDROID_SDK_ROOT = androidHome composition;
            # NixOS cannot run the generic-Linux aapt2 that AGP downloads from
            # Maven, so point AGP at the SDK's patched copy instead.
            GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${androidHome composition}/build-tools/${buildToolsVersion}/aapt2";

            shellHook = ''
              export ANDROID_AVD_HOME="$PWD/.android/avd"
              export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
            '';
          };

        # Shared setup for the app scripts: find the checkout, then point Gradle
        # at the JDK and Android SDK from this flake.
        projectPreamble = ''
          # Walk up until we find the project (the directory with a Gradle
          # build).
          dir="$PWD"
          while [ "$dir" != "/" ] && [ ! -f "$dir/settings.gradle.kts" ] && [ ! -f "$dir/settings.gradle" ]; do
            dir="$(dirname "$dir")"
          done
          if [ "$dir" = "/" ]; then
            echo "error: no Gradle project found above $PWD" >&2
            exit 1
          fi
          cd "$dir"

          export JAVA_HOME="${jdk.home}"
          export ANDROID_HOME="${androidHome sdk}"
          export ANDROID_SDK_ROOT="$ANDROID_HOME"
          export GRADLE_OPTS="-Dorg.gradle.project.android.aapt2FromMavenOverride=${androidHome sdk}/build-tools/${buildToolsVersion}/aapt2"
          export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/${buildToolsVersion}:$PATH"
        '';

        # Gradle drives the actual Android build. Nixpkgs no longer ships
        # buildGradleAndroidApplication, and a sandboxed Gradle build would need
        # every Maven artifact vendored, so these apps run nixpkgs' Gradle.
        # There is no wrapper: everything uses ${gradle}/bin/gradle, so no Gradle
        # distribution is fetched from services.gradle.org at runtime.
        mkGradleApp =
          {
            name,
            task,
            description ? "Run Gradle ${task}",
          }:
          {
            type = "app";
            program = "${
              pkgs.writeShellApplication {
                inherit name;
                runtimeInputs = [
                  jdk
                  gradle
                ];
                text = ''
                  ${projectPreamble}
                  exec ${gradle}/bin/gradle --no-daemon ${task} "$@"
                '';
              }
            }/bin/${name}";
            meta.description = description;
          };

        # Build an APK/AAB and copy it into the current directory. An optional
        # argument overrides the output path.
        mkBuildApp =
          {
            name,
            task,
            artifact,
            defaultOutput,
            description,
          }:
          {
            type = "app";
            program = "${
              pkgs.writeShellApplication {
                inherit name;
                runtimeInputs = [
                  jdk
                  gradle
                  pkgs.coreutils
                ];
                text = ''
                  ${projectPreamble}

                  out=''${1:-${defaultOutput}}

                  ${gradle}/bin/gradle --no-daemon ${task}
                  cp -f ${artifact} "$out"
                  chmod u+w "$out"
                  echo "wrote $out ($(du -h "$out" | cut -f1))"
                '';
              }
            }/bin/${name}";
            meta.description = description;
          };

        # Build, install on the connected phone and launch it. Release builds
        # are re-signed first, with a YubiKey (`--pkcs11`) or a local keystore.
        mkInstallApp =
          {
            name,
            task,
            apk,
            signed ? false,
            description,
          }:
          {
            type = "app";
            program = "${
              pkgs.writeShellApplication {
                inherit name;
                runtimeInputs = [
                  jdk
                  gradle
                  sdk.androidsdk
                  pkgs.coreutils
                  pkgs.opensc
                  pkgs.yubico-piv-tool
                ];
                text = ''
                  ${projectPreamble}

                  ${gradle}/bin/gradle --no-daemon ${task}

                  tmp=$(mktemp --suffix=.apk)
                  trap 'rm -f "$tmp"' EXIT
                  cp -f ${apk} "$tmp"
                  chmod u+w "$tmp"

                  ${lib.optionalString signed ''
                    # The Gradle APK is signed with the debug key, so re-sign
                    # it with the key you pass: a YubiKey (`--pkcs11`), or the
                    # local keystore by default.
                    ${sign}/bin/kibo-sign "$@" "$tmp"
                  ''}

                  devices=$(adb devices | awk 'NR > 1 && $2 == "device"' | wc -l)
                  if [[ -z ''${ANDROID_SERIAL:-} && $devices -gt 1 ]]; then
                    echo "more than one device is connected; pick one with ANDROID_SERIAL=<serial>" >&2
                    adb devices >&2
                    exit 1
                  fi
                  if ((devices == 0)); then
                    echo "no device connected; plug in a phone and enable USB debugging" >&2
                    adb devices >&2
                    exit 1
                  fi

                  adb install -r "$tmp"
                  adb shell am start -n ${activity}
                  echo "${name} installed and launched"
                '';
              }
            }/bin/${name}";
            meta.description = description;
          };

        # Sign (or re-sign) an APK or an AAB with the user's key: a local
        # keystore, or a PKCS#11 token such as a YubiKey.
        #
        # APKs are signed with apksigner (v1/v2/v3 signatures); AABs are plain
        # JARs, so they are signed with jarsigner (the v1 JAR signature Play
        # expects).
        #
        # The PIN is prompted for and passes to the signer through the
        # environment of that one process: it never appears in argv (`ps`) or
        # shell history.
        #
        # Careful when editing the script below: it is a Nix indented string, so
        # bash's `${...}` has to be written `''${...}`, otherwise Nix
        # interpolates it at evaluation time.
        sign = pkgs.writeShellScriptBin "kibo-sign" ''
          set -euo pipefail

          export PATH=${
            lib.makeBinPath [
              sdk.androidsdk
              jdk
              pkgs.opensc
              pkgs.coreutils
              pkgs.gnused
              pkgs.gnugrep
              pkgs.zip
            ]
          }:${androidHome sdk}/build-tools/${buildToolsVersion}:$PATH

          opensc_pkcs11=${pkgs.opensc}/lib/opensc-pkcs11.so
          ykcs11=${pkgs.yubico-piv-tool}/lib/libykcs11.so

          usage() {
            cat <<'EOF'
          usage: kibo-sign [options] [APK|AAB]
                 (default: ./app/build/outputs/apk/release/app-release.apk)

          Signs (or re-signs) an APK or an AAB in place. The kind is inferred
          from the file name: *.aab is signed with jarsigner, anything else
          with apksigner.

          Keystore (default)
            APP_KEYSTORE           default: ~/.android/kibo-release.keystore
            APP_KEYSTORE_PASSWORD  default: kibo
          (the keystore is created on first use)

          PKCS#11 token (YubiKey, Nitrokey, HSM): keep the key on the device
            --pkcs11              sign with a token
            --list                show the token, its keys and certificates
            --alias NAME          key to use (default: auto-detected)
            --slot N              slotListIndex, default 0
            --lib PATH            PKCS#11 module: Yubico's libykcs11 by default,
                                  OpenSC as a fallback
          The PIN is asked for interactively (or read from stdin when piped).
          APP_PKCS11_PIN can still be set for scripts, APP_PKCS11_LIB/SLOT/ALIAS
          work as defaults for the options above.
          EOF
          }

          token_hints() {
            cat >&2 <<'EOF'

          Things that usually go wrong:
            * no token: is the YubiKey plugged in? On NixOS enable pcscd
              (services.pcscd.enable = true) and check with `pcsc_scan`.
            * wrong PIN: three failures block the PIN. Unblock with the PUK:
              `ykman piv access unblock-pin`, then `ykman piv access change-pin`.
            * no certificate on the token: create one in the signing slot 9c:
              ykman piv keys generate --pin-policy once --algorithm RSA2048 \\
                9c pubkey.pem
              ykman piv certificates generate --subject "CN=... upload" 9c pubkey.pem
            * a P-384/P-521 key cannot sign APKs; Android accepts RSA
              2048/3072/4096 and EC P-256. Play accepts the same for AABs.
            * touch policy "always": touch the key once per signature scheme.
            * PIN policy "always" (CKA_ALWAYS_AUTHENTICATE): Java's PKCS#11
              provider cannot re-enter the PIN for every signature, so it fails
              with CKR_USER_NOT_LOGGED_IN. Check with `ykman piv keys info 9c`
              and regenerate the signing key with --pin-policy once.
            `kibo-sign --list` shows what the token actually holds.
          EOF
          }

          # Show the token, its certificates and their key algorithms.
          list_token() {
            local module=$1 info
            if ! info=$(pkcs11-tool --module "$module" --list-slots 2>&1); then
              echo "$info" >&2
              token_hints
              return 1
            fi
            echo "$info"
            echo
            echo "Certificates:"
            pkcs11-tool --module "$module" --list-objects --type cert 2>/dev/null |
              sed -n 's/^  label: */  - /p'
            echo "Keys:"
            pkcs11-tool --module "$module" --list-objects --type pubkey 2>/dev/null |
              grep -E "^Public Key Object|^  label:" | sed 's/^/  /'
          }

          # Choose the certificate to sign with: --alias wins, then the PIV
          # digital-signature slot, then a sole certificate, then ask.
          pick_alias() {
            local module=$1 cert choice
            if [[ -n $alias ]]; then
              printf '%s' "$alias"
              return 0
            fi
            mapfile -t certs < <(
              pkcs11-tool --module "$module" --list-objects --type cert 2>/dev/null |
                sed -n 's/^  label: *//p'
            )
            ((''${#certs[@]})) || return 1
            for cert in "''${certs[@]}"; do
              case "$cert" in
                *"Digital Signature"*)
                  printf '%s' "$cert"
                  return 0
                  ;;
              esac
            done
            if ((''${#certs[@]} == 1)); then
              printf '%s' "''${certs[0]}"
              return 0
            fi
            echo "several keys on the token:" >&2
            local i
            for i in "''${!certs[@]}"; do
              echo "  $((i + 1))) ''${certs[i]}" >&2
            done
            read -r -p "Which one? " choice
            printf '%s' "''${certs[choice - 1]:?invalid choice}"
          }

          # Read the PIN without echoing it, printing one '*' per keystroke.
          read_pin() {
            local pin="" char=""
            if [[ -n ''${APP_PKCS11_PIN:-} ]]; then
              printf '%s' "$APP_PKCS11_PIN"
              return 0
            fi
            if [[ ! -t 0 ]]; then
              # Piped, e.g. `pass show yubikey | kibo-sign --pkcs11 app.apk`
              IFS= read -r pin || true
              printf '%s' "$pin"
              return 0
            fi
            printf 'YubiKey PIN: ' >&2
            while IFS= read -r -s -n1 char; do
              case "$char" in
                "")
                  break # Enter
                  ;;
                $'\x7f' | $'\b') # Backspace
                  if [[ -n $pin ]]; then
                    pin=''${pin%?}
                    printf '\b \b' >&2
                  fi
                  ;;
                *)
                  pin+=$char
                  printf '*' >&2
                  ;;
              esac
            done
            printf '\n' >&2
            printf '%s' "$pin"
          }

          artifact=""
          alias=""
          slot=''${APP_PKCS11_SLOT:-0}
          module=''${APP_PKCS11_LIB:-}
          use_token=0
          list_only=0

          while (($#)); do
            case "$1" in
              --pkcs11) use_token=1 ;;
              --list) list_only=1; use_token=1 ;;
              --alias) use_token=1; alias=''${2:?--alias needs a value}; shift ;;
              --slot) use_token=1; slot=''${2:?--slot needs a value}; shift ;;
              --lib) use_token=1; module=''${2:?--lib needs a value}; shift ;;
              -h | --help) usage; exit 0 ;;
              -*) echo "unknown option: $1" >&2; usage >&2; exit 2 ;;
              *) artifact=$1 ;;
            esac
            shift
          done

          # Older behaviour: the environment selects the token as well.
          if [[ -n ''${APP_PKCS11_LIB:-} || -n ''${APP_PKCS11_PIN:-} ]]; then
            use_token=1
          fi
          [[ -n ''${APP_PKCS11_ALIAS:-} ]] && alias=$APP_PKCS11_ALIAS
          requested_alias=$alias

          if ((list_only)); then
            # Show the first module that actually sees a token.
            for candidate in "''${module:-$ykcs11}" "$ykcs11" "$opensc_pkcs11"; do
              [[ -f $candidate ]] || continue
              if pkcs11-tool --module "$candidate" --list-slots 2>/dev/null |
                grep -q "token label"; then
                list_token "$candidate"
                exit $?
              fi
            done
            echo "no PKCS#11 token found (is the YubiKey plugged in?)" >&2
            token_hints
            exit 1
          fi

          artifact=''${artifact:-./app/build/outputs/apk/release/app-release.apk}
          [[ -f $artifact ]] || { echo "no such file: $artifact" >&2; exit 1; }

          # Play takes AABs (JARs), devices take APKs. The extension decides
          # which signer and which verifier are used.
          is_bundle=0
          case "$artifact" in
            *.aab) is_bundle=1 ;;
          esac

          # Gradle signs the bundle it produces (with the debug key when no
          # release keystore is configured). jarsigner adds a signature
          # instead of replacing one, so the old signature files have to go
          # first; otherwise the result fails verification. zip exits 12 when
          # there is nothing to remove (an unsigned bundle).
          if ((is_bundle)); then
            status=0
            zip -q -d "$artifact" \
              'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.DSA' 'META-INF/*.EC' \
              2>/dev/null || status=$?
            if ((status != 0 && status != 12)); then
              echo "could not remove the old signature from $artifact (zip: $status)" >&2
              exit 1
            fi
          fi

          if ((use_token)); then
            # Yubico's own module is the one that keeps the PIV login alive
            # between the KeyStore lookup and the signature; OpenSC is used as a
            # fallback (and is what other tokens need). --lib picks only one.
            if [[ -n $module ]]; then
              modules=("$module")
            else
              modules=("$ykcs11" "$opensc_pkcs11")
            fi

            pin=""
            signed=0
            for module in "''${modules[@]}"; do
              [[ -f $module ]] || {
                echo "PKCS#11 module not found: $module" >&2
                continue
              }
              if ! info=$(pkcs11-tool --module "$module" --list-slots 2>&1) ||
                ! grep -q "token label" <<<"$info"; then
                echo "no token via ''${module##*/}" >&2
                continue
              fi

              label=$(sed -n 's/.*token label *: *//p' <<<"$info" | head -1)
              serial=$(sed -n 's/.*serial num *: *//p' <<<"$info" | head -1)
              echo "token: $label ($serial) via ''${module##*/}"

              alias=$requested_alias
              if ! alias=$(pick_alias "$module"); then
                echo "no certificate on the token" >&2
                token_hints
                exit 1
              fi
              echo "key:   $alias"

              config=$(mktemp)
              trap 'rm -f "$config"; unset APP_PKCS11_PIN' EXIT
              {
                echo "name=kibo-token"
                echo "library=$module"
                echo "slotListIndex=$slot"
              } >"$config"

              # apksigner and jarsigner instantiate SunPKCS11 through
              # reflection, and the JDK does not export that package: apksigner
              # runs in the unnamed module, the jar tool in jdk.jartool. Only the
              # launcher's JDK_JAVA_OPTIONS accepts module options (not
              # JAVA_TOOL_OPTIONS).
              export JDK_JAVA_OPTIONS="''${JDK_JAVA_OPTIONS:-} --add-exports jdk.crypto.cryptoki/sun.security.pkcs11=ALL-UNNAMED --add-exports jdk.crypto.cryptoki/sun.security.pkcs11=jdk.jartool"

              if [[ -z ''${pin:-} ]]; then
                pin=$(read_pin)
                if [[ -z ''${pin:-} ]]; then
                  echo "empty PIN" >&2
                  exit 1
                fi
                # The PIN goes through the environment of this one command, not
                # argv, and stays around for a retry with the other module.
                export APP_PKCS11_PIN=$pin
                unset pin
              fi

              echo "signing $artifact (touch the key if it blinks)"
              # `--provider-class`/`-providerClass` installs SunPKCS11 in the
              # JCA: without it the KeyStore hands out a key that no provider
              # can sign with ("No installed provider supports this key").
              ok=0
              if ((is_bundle)); then
                # An AAB is a JAR: jarsigner writes the v1 JAR signature Play
                # expects. It infers SHA-256 and RSA/ECDSA from the key.
                if output=$(jarsigner \
                  -keystore NONE \
                  -storetype PKCS11 \
                  -providerClass sun.security.pkcs11.SunPKCS11 \
                  -providerArg "$config" \
                  -storepass:env APP_PKCS11_PIN \
                  "$artifact" "$alias" 2>&1); then
                  ok=1
                fi
              else
                if output=$(apksigner sign \
                  --ks NONE \
                  --ks-type PKCS11 \
                  --provider-class sun.security.pkcs11.SunPKCS11 \
                  --provider-arg "$config" \
                  --ks-key-alias "$alias" \
                  --ks-pass env:APP_PKCS11_PIN \
                  --key-pass env:APP_PKCS11_PIN \
                  "$artifact" 2>&1); then
                  ok=1
                fi
              fi
              if ((ok)); then
                grep -v '^NOTE: Picked up JDK_JAVA_OPTIONS' <<<"$output" >&2 || true
                signed=1
                break
              fi

              grep -v '^NOTE: Picked up JDK_JAVA_OPTIONS' <<<"$output" >&2 || true
              # Never retry a rejected PIN: three failures block the card.
              if grep -qE 'FailedLoginException|CKR_PIN_INCORRECT|CKR_PIN_LOCKED' <<<"$output"; then
                token_hints
                exit 1
              fi
              if grep -q 'CKR_USER_NOT_LOGGED_IN' <<<"$output"; then
                cat >&2 <<'EOF'
          the token logged out between loading the key and signing it. Java's
          PKCS#11 provider cannot re-enter the PIN for every signature, which a
          key with PIN policy "always" demands (CKA_ALWAYS_AUTHENTICATE).
          `ykman piv keys info 9c` shows it; if it says "PIN required for use:
          ALWAYS", regenerate the signing key with --pin-policy once.
          EOF
              fi
              echo "''${module##*/} could not sign with this token; trying the next PKCS#11 module" >&2
            done

            if ((signed == 0)); then
              echo "could not sign with any PKCS#11 module" >&2
              token_hints
              exit 1
            fi
          else
            keystore=''${APP_KEYSTORE:-$HOME/.android/kibo-release.keystore}
            password=''${APP_KEYSTORE_PASSWORD:-kibo}

            if [[ ! -f $keystore ]]; then
              echo "creating keystore $keystore"
              mkdir -p "$(dirname "$keystore")"
              keytool -genkeypair -noprompt \
                -keystore "$keystore" \
                -storepass "$password" -keypass "$password" \
                -alias kibo -keyalg RSA -keysize 2048 -validity 10000 \
                -dname "CN=Kibo, O=Kibo, C=US"
            fi

            # jarsigner needs the key alias, while apksigner just takes the
            # only key in the keystore.
            export APP_KEYSTORE_PASSWORD=$password

            if ((is_bundle)); then
              alias=$(LC_ALL=C keytool -list -v -keystore "$keystore" \
                -storepass:env APP_KEYSTORE_PASSWORD 2>/dev/null |
                sed -n 's/^Alias name: //p' | head -1 || true)
              if [[ -z $alias ]]; then
                echo "no private key entry in $keystore" >&2
                exit 1
              fi
              jarsigner \
                -keystore "$keystore" \
                -storetype PKCS12 \
                -storepass:env APP_KEYSTORE_PASSWORD \
                "$artifact" "$alias"
            else
              apksigner sign \
                --ks "$keystore" \
                --ks-pass "pass:$password" \
                --key-pass "pass:$password" \
                "$artifact"
            fi
          fi

          # sed reads all of its input (head would close the pipe and, with
          # pipefail, make a successful signing look like a failure).
          if ((is_bundle)); then
            jarsigner -verify -certs "$artifact" | sed -n '1,4p'
          else
            apksigner verify --print-certs "$artifact" | sed -n '1,3p'
          fi
        '';

        # Build, sign (YubiKey with --pkcs11) and upload an AAB to Google Play
        # in one go. The Play Developer API authenticates with a service-account
        # JSON key; see the README for the one-time setup.
        publish = pkgs.writeShellApplication {
          name = "kibo-publish";
          runtimeInputs = [
            jdk
            gradle
            pkgs.curl
            pkgs.jq
            pkgs.openssl
            pkgs.coreutils
          ];
          text = ''
            api=https://androidpublisher.googleapis.com/androidpublisher/v3
            upload_api=https://androidpublisher.googleapis.com/upload/androidpublisher/v3

            usage() {
              cat <<'EOF'
            usage: kibo-publish [options] [AAB]

            Builds the release AAB, signs it (YubiKey with --pkcs11) and uploads
            it to Google Play. Without an AAB argument it runs bundleRelease
            first; the default artifact is
            app/build/outputs/bundle/release/app-release.aab.

            Options:
              --track NAME          internal (default), alpha, beta, production
              --status STATE        completed (default), draft, inProgress, halted
              --fraction N          user fraction, for --status inProgress
              --release-name NAME   release name shown in the Play Console
              --service-account F   Play service-account JSON, default
                                    ~/.config/kibo/play-service-account.json
                                    (or PLAY_SERVICE_ACCOUNT)
              --package ID          application id, default ${appId}
              --no-build            use the existing AAB

            Signer options are passed to kibo-sign:
              --pkcs11 --alias NAME --slot N --lib PATH

            The service account must be invited in the Play Console with
            release permissions, and the app must already exist there.
            EOF
            }

            track=internal
            status=completed
            fraction=""
            release_name=""
            package="${appId}"
            service_account=''${PLAY_SERVICE_ACCOUNT:-$HOME/.config/kibo/play-service-account.json}
            artifact=""
            build=1
            sign_args=()

            while (($#)); do
              case "$1" in
                --track) track=''${2:?--track needs a value}; shift ;;
                --status) status=''${2:?--status needs a value}; shift ;;
                --fraction) fraction=''${2:?--fraction needs a value}; shift ;;
                --release-name) release_name=''${2:?--release-name needs a value}; shift ;;
                --service-account) service_account=''${2:?--service-account needs a value}; shift ;;
                --package) package=''${2:?--package needs a value}; shift ;;
                --no-build) build=0 ;;
                --pkcs11) sign_args+=(--pkcs11) ;;
                --alias | --slot | --lib)
                  sign_args+=("$1" "''${2:?$1 needs a value}")
                  shift
                  ;;
                -h | --help) usage; exit 0 ;;
                -*) echo "unknown option: $1" >&2; usage >&2; exit 2 ;;
                *) artifact=$1 ;;
              esac
              shift
            done

            case $status in
              draft | completed | inProgress | halted) ;;
              *) echo "invalid --status: $status" >&2; exit 2 ;;
            esac
            if [[ -n $fraction && $status != inProgress ]]; then
              echo "--fraction only applies to --status inProgress" >&2
              exit 2
            fi
            if [[ ! -f $service_account ]]; then
              echo "service-account JSON not found: $service_account" >&2
              echo "create one in Google Cloud, enable the Google Play Android" >&2
              echo "Developer API, invite it in the Play Console, then save the" >&2
              echo "JSON there or point --service-account at it (see README)" >&2
              exit 1
            fi

            ${projectPreamble}

            if ((build)); then
              ${gradle}/bin/gradle --no-daemon bundleRelease
            fi

            aab=''${artifact:-app/build/outputs/bundle/release/app-release.aab}
            [[ -f $aab ]] || { echo "no such AAB: $aab" >&2; exit 1; }

            ${sign}/bin/kibo-sign "''${sign_args[@]}" "$aab"

            client_email=$(jq -er .client_email "$service_account")
            keyfile=$(mktemp)
            assertion=$(mktemp)
            response=$(mktemp)
            chmod 600 "$keyfile" "$assertion"
            jq -er .private_key "$service_account" >"$keyfile"

            edit=""
            token=""
            cleanup() {
              rm -f "$keyfile" "$assertion" "$response"
              if [[ -n $edit && -n $token ]]; then
                curl -sS -X DELETE \
                  "$api/applications/$package/edits/$edit" \
                  --connect-timeout 5 --max-time 10 \
                  -H "Authorization: Bearer $token" >/dev/null 2>&1 || true
              fi
            }
            trap cleanup EXIT

            # Service-account credentials: a JWT assertion signed with the
            # JSON's private key, exchanged for an OAuth2 access token.
            now=$(date +%s)
            base64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }
            header=$(printf '%s' '{"alg":"RS256","typ":"JWT"}' | base64url)
            claims=$(jq -nc \
              --arg iss "$client_email" \
              --arg scope https://www.googleapis.com/auth/androidpublisher \
              --arg aud https://oauth2.googleapis.com/token \
              --argjson iat "$now" --argjson exp "$((now + 3600))" \
              '{iss: $iss, scope: $scope, aud: $aud, iat: $iat, exp: $exp}' |
              base64url)
            signature=$(printf '%s.%s' "$header" "$claims" |
              openssl dgst -sha256 -sign "$keyfile" | base64url)
            printf '%s.%s.%s' "$header" "$claims" "$signature" >"$assertion"

            token_response=$(curl -sS --connect-timeout 10 --max-time 60 \
              https://oauth2.googleapis.com/token \
              --data-urlencode 'grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer' \
              --data-urlencode "assertion@$assertion") || {
              echo "could not reach the Google OAuth token endpoint" >&2
              exit 1
            }
            if ! token=$(jq -er .access_token <<<"$token_response" 2>/dev/null); then
              echo "Google OAuth rejected the service account:" >&2
              jq -r '.error_description // .error // .' <<<"$token_response" >&2 ||
                printf '%s\n' "$token_response" >&2
              exit 1
            fi

            call() {
              local method=$1 url=$2 code
              shift 2
              code=$(curl -sS -o "$response" -w '%{http_code}' -X "$method" "$url" \
                --connect-timeout 10 --max-time 300 \
                -H "Authorization: Bearer $token" "$@") || {
                echo "request failed: $method $url" >&2
                exit 1
              }
              if [[ $code != 2* ]]; then
                echo "Google Play API error (HTTP $code):" >&2
                if ! jq -er '.error.message' "$response" 2>/dev/null >&2; then
                  cat "$response" >&2
                fi
                exit 1
              fi
              cat "$response"
            }

            edit=$(call POST "$api/applications/$package/edits" \
              -H 'Content-Type: application/json' -d '{}' | jq -er .id)

            echo "uploading $aab to $package ($track, $status)"
            uploaded=$(call POST \
              "$upload_api/applications/$package/edits/$edit/bundles?uploadType=media&ackBundle=true" \
              -H 'Content-Type: application/octet-stream' --data-binary @"$aab")
            version_code=$(jq -er .versionCode <<<"$uploaded")
            echo "uploaded versionCode $version_code"

            release=$(jq -nc \
              --arg name "$release_name" \
              --arg status "$status" \
              --arg code "$version_code" \
              --arg fraction "$fraction" \
              '{releases: [({versionCodes: [$code], status: $status}
                + (if $name == "" then {} else {name: $name} end)
                + (if $fraction == "" then {} else {userFraction: ($fraction | tonumber)} end))]}')
            call PUT "$api/applications/$package/edits/$edit/tracks/$track" \
              -H 'Content-Type: application/json' -d "$release" >/dev/null
            call POST "$api/applications/$package/edits/$edit:commit" \
              -H 'Content-Type: application/json' -d '{}' >/dev/null
            edit=""

            echo "released versionCode $version_code to $track ($status)"
          '';
        };

        apps' =
          let
            build-debug = mkBuildApp {
              name = "build-debug";
              task = "assembleDebug";
              artifact = debugApk;
              defaultOutput = "kibo-debug.apk";
              description = "Build the debug APK and copy it to ./kibo-debug.apk";
            };
            build-release = mkBuildApp {
              name = "build-release";
              task = "assembleRelease";
              artifact = releaseApk;
              defaultOutput = "kibo-release.apk";
              description = "Build the release APK and copy it to ./kibo-release.apk";
            };
            build-bundle = mkBuildApp {
              name = "build-bundle";
              task = "bundleRelease";
              artifact = releaseAab;
              defaultOutput = "kibo-release.aab";
              description = "Build the release AAB (for Play) and copy it to ./kibo-release.aab";
            };
            install-debug = mkInstallApp {
              name = "install-debug";
              task = "assembleDebug";
              apk = debugApk;
              description = "Build the debug APK and install it on the connected phone";
            };
            install-release = mkInstallApp {
              name = "install-release";
              task = "assembleRelease";
              apk = releaseApk;
              signed = true;
              description = "Build the release APK, sign it (YubiKey with --pkcs11), install it and launch it";
            };
          in
          {
            inherit
              build-debug
              build-release
              build-bundle
              install-debug
              install-release
              ;

            # Aliases: the old `apk-*` names now copy the APK out as well.
            apk-debug = build-debug;
            apk-release = build-release;
            apk = build-debug;
            release = build-release;
            bundle = build-bundle;
            install = install-debug;

            sign = {
              type = "app";
              program = "${sign}/bin/kibo-sign";
              meta.description = "Sign an APK or AAB with your keystore or a PKCS#11 token (YubiKey)";
            };

            publish = {
              type = "app";
              program = "${publish}/bin/kibo-publish";
              meta.description = "Build, sign (YubiKey with --pkcs11) and upload the AAB to Google Play";
            };

            lint = mkGradleApp {
              name = "lint";
              task = "lintDebug";
            };
            test = mkGradleApp {
              name = "test";
              task = "testDebugUnitTest";
            };
            clean = mkGradleApp {
              name = "clean";
              task = "clean";
            };
          };
      in
      {
        apps = apps' // {
          # Debug is the everyday build, release is what gets shipped.
          default = apps'.build-debug;
        };

        devShells = {
          default = mkAndroidShell {
            name = "kibo";
            composition = sdk;
            extraPackages = [
              pkgs.opensc
              pkgs.yubico-piv-tool
              pkgs.pcsc-tools
            ];
          };
        }
        // lib.optionalAttrs pkgs.stdenv.hostPlatform.isx86_64 {
          emulator = mkAndroidShell {
            name = "kibo-emulator";
            composition = emulatorSdk;
          };
        };
      }
    );
}
