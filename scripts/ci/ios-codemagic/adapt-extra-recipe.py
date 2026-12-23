"""Adapt the existing recipes for the verified Codemagic environment."""
import sys
from pathlib import Path


def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError(f"Expected exactly one occurrence of: {old}")
    return text.replace(old, new)


def adapt(repo, proof):
    original = repo / "scripts/ci/ios-th-extra/run.sh"
    lines = original.read_text().splitlines(keepends=True)
    if lines[4].strip() != "source scripts/ci/ios-th-resume/resume-accept.sh" or lines[5].strip() != 'extra_recipe="$repo/scripts/ci/ios-th-extra"':
        raise ValueError("Existing recipe prologue changed")
    body = "".join(lines[5:])
    for comment in (
        "  # GHC 9.6.3's compatibility library delegates to the existing ghc-bignum backend.",
        "# Permit only the pinned compatibility boot library; all others stay installed.",
    ):
        body = replace_once(body, comment + "\n", comment.replace("#", "--", 1) + "\n")
    body = replace_once(body, '--hsc2hs-option="--cc=$work/toolchain/aarch64-apple-ios-clang"', '--hsc2hs-option="--cc=$work/toolchain/aarch64-apple-ios-native-clang"')
    body = replace_once(body, '"$repo/scripts/ci/ios-th-integration/audit-target.py"', '"$proof/audit-target.py"')
    (proof / "extra-recipe.sh").write_text(body)

    # Read the complete library dependency graph. Cabal's legacy package-unit
    # form puts the main library's dependencies under components.lib.
    audit = (repo / "scripts/ci/ios-th-integration/audit-target.py").read_text()
    audit = replace_once(audit, '    for dependency in items[unit].get("depends", []):\n        visit(dependency)', '''    item = items[unit]
    dependencies = item.get("depends", [])
    if "components" in item:
        components = item["components"]
        if set(components) != {"lib"} or components["lib"].get("exe-depends"):
            raise SystemExit(f"Unexpected package-unit components: {unit}")
        dependencies = components["lib"]["depends"]
    for dependency in dependencies:
        visit(dependency)''')
    audit = replace_once(audit, '    if item.get("component-name", "lib") != "lib":\n        raise SystemExit(f"Non-library component in target closure: {unit}")', '''    component = item.get("component-name", "lib")
    internal_attoparsec = component == "lib:attoparsec-internal" and item["pkg-name"] == "attoparsec"
    if component != "lib" and not internal_attoparsec:
        raise SystemExit(f"Non-library or unsupported component in target closure: {unit}")''')
    audit = replace_once(audit, '    if data["name"] != item["pkg-name"] or data["version"] != item["pkg-version"]:', '''    expected_name = "z-attoparsec-z-attoparsec-internal" if internal_attoparsec else item["pkg-name"]
    if internal_attoparsec and (data.get("package-name", "attoparsec") != "attoparsec" or data.get("lib-name", "attoparsec-internal") != "attoparsec-internal"):
        raise SystemExit(f"Registered internal library identity disagrees: {unit}")
    if data["name"] != expected_name or data["version"] != item["pkg-version"]:''')
    audit = replace_once(audit, 'verified.append({"name": data["name"], "unit": unit, "version": data["version"], "abi": data.get("abi"),', 'verified.append({"name": item["pkg-name"], "component": component, "unit": unit, "version": data["version"], "abi": data.get("abi"),')
    (proof / "audit-target.py").write_text(audit)


if __name__ == "__main__":
    adapt(*map(Path, sys.argv[1:]))
