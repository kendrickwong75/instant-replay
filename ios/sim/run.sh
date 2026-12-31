cd "$(dirname "$0")/.."; mkdir -p /tmp/simshots
ruby -e '
require "xcodeproj"
p = Xcodeproj::Project.open("InstantReplay.xcodeproj"); app = p.targets.first
t = p.new_target(:ui_test_bundle, "SimTests", :ios, "17.0")
t.add_file_references([p.main_group.new_group("UITests", "UITests").new_file("SimTests.swift")]); t.add_dependency(app)
t.build_configurations.each { |c| c.build_settings.merge!("TEST_TARGET_NAME" => app.name, "GENERATE_INFOPLIST_FILE" => "YES", "PRODUCT_BUNDLE_IDENTIFIER" => "dev.instantreplay.simtests", "SWIFT_VERSION" => "5.0", "PRODUCT_NAME" => "SimTests", "CODE_SIGNING_ALLOWED" => "NO") }
p.save; s = Xcodeproj::XCScheme.new; s.add_build_target(app); s.add_test_target(t); s.set_launch_target(app); s.save_as(p.path, "Sim")' || { gem install xcodeproj; exit 1; }
ID=$(xcrun simctl list devices available -j | python3 -c 'import json,sys; d=json.load(sys.stdin)["devices"]; print([x["udid"] for k in sorted(d) if "iOS" in k for x in d[k] if x["name"] in ("iPhone 16","iPhone 15")][-1])')
xcrun simctl boot $ID; xcrun simctl bootstatus $ID > /dev/null
A="-project InstantReplay.xcodeproj -scheme Sim -destination id=$ID -derivedDataPath /tmp/dd"
xcodebuild build-for-testing $A > /tmp/test.log 2>&1
P=/tmp/dd/Build/Products/Debug-iphonesimulator/InstantReplay.app; B=$(/usr/libexec/PlistBuddy -c 'Print CFBundleIdentifier' $P/Info.plist)
xcrun simctl install $ID $P; xcrun simctl privacy $ID grant photos $B; echo "RES grant $? $B"
xcodebuild test-without-building $A >> /tmp/test.log 2>&1; echo "RES xcodebuild exit $?"
grep -E 'error:|warning: .*App/|^RES|SIM |TEST (SUCC|FAIL)|crash' /tmp/test.log | sort -u | cut -c1-300 | head -80; grep '^RES' /tmp/test.log
BID=$(/usr/libexec/PlistBuddy -c 'Print CFBundleIdentifier' /tmp/dd/Build/Products/Debug-iphonesimulator/InstantReplay.app/Info.plist)
D=$(xcrun simctl get_app_container $ID $BID data); ls -la "$D/Documents" | sed 's/^/RES /'
swiftc -suppress-warnings sim/check.swift -o /tmp/check && /tmp/check "$D"/Documents/*.{jpg,mov}
sed "s/^/RES log /" "$D/Documents/log.txt"; find ~/Library/Developer/CoreSimulator/Devices/$ID/data/Media/DCIM -type f | sed "s/^/RES dcim /"; find ~/Library/Developer/CoreSimulator/Devices/$ID/data/Media/DCIM -type f -newer /tmp/dd/Build/Products \( -iname "*.mov" -o -iname "*.jpg" \) -exec /tmp/check {} +
cd /tmp/simshots; for f in *.jpg; do sips -Z 900 $f > /dev/null; done; tar cz . | base64 -b 76 | sed 's/^/B64 /'
