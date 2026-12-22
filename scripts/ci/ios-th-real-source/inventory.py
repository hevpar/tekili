"""Parse TH syntax nodes and classify generator behavior from reviewed sources."""
import argparse
import csv
import re
from collections import Counter
from pathlib import Path

from tree_sitter import Language, Parser
import tree_sitter_haskell

parser = Parser(Language(tree_sitter_haskell.language()))
KINDS = {"top_splice", "splice", "quasiquote", "quote", "typed_quote", "quoted_decls"}


def behavior(kind, code):
    code = code.lstrip()
    # Quotes construct syntax; only their enclosing executed splice evaluates it.
    if kind in {"quote", "typed_quote", "quoted_decls"}:
        return ("TH quotation", "AST construction; nested splices separately listed", "template-haskell 2.20", "Depends on referenced names", "Raw AST transport required for exact names")
    if kind == "quasiquote":
        if code.startswith("[sql|"):
            return ("sql (QuasiQuoter.quoteExp)", "sqlExp = appE [| fromString :: String -> Query |] . stringE; no IO/reify/finalizer in SQLite generator", "sqlcipher-simple pinned a46bd36; PostgreSQL when CPP selects it", "SQL text unchanged; Query type/backend dependent", "Conditional: preserve literal and exact Query target type; PostgreSQL path separate")
        if code.startswith("[r|"):
            return ("r (raw-strings-qq.quoteExp)", "LitE . StringL . normaliseNewlines; no IO/reify/finalizer", "raw-strings-qq 1.1", "Usually platform-independent; caller type checked", "Conditional: exact text, newline normalization and target type required")
        return ("unknown quoter", "Unresolved generator", "Unresolved", "Unresolved", "BLOCKED pending source review")
    if "embedFile" in code:
        return ("Data.FileEmbed.embedFile", "runIO reads file; qAddDependentFile; bsToExp emits BytesPrimL, unsafePackAddressLen, unsafePerformIO", "file-embed 0.0.15.0; bytestring 0.11.*; exact file bytes", "Bytes independent; target bytestring ABI required", "Specialized raw byte AST transfer, not pprint; dependency hash and target byte checks required")
    if "bsToExp" in code:
        return ("Data.FileEmbed.bsToExp", "AST constructor for ByteString; BytesPrimL carries raw bytes", "file-embed 0.0.15.0, template-haskell, bytestring", "Raw bytes independent; target runtime function names/ABI required", "Specialized binary AST transfer")
    if "return chars" in code:
        return ("file-embed dummySpaceWith nested splice", "StringPrimL generated from magic and padding; no additional IO", "file-embed 0.0.15.0, bytestring, template-haskell", "Depends on supplied data and target bytestring ABI", "Separate inject/dummySpace behavior must be tested if used")
    aeson = re.search(r"\b(JQ|J)\.(deriveJSON|deriveToJSON|deriveFromJSON|mkParseJSON|mkToJSON|mkToEncoding)\b", code)
    if aeson:
        dependent = "Target options depend on darwin_HOST_OS/swiftJSON" if "sumTypeJSON" in code else "Options locally reviewed; type/instances and package identities must match"
        return (aeson.group(0), "Aeson TH reifyDatatype/reify; newName; generated calls to exact public/internal names; no direct runIO/addTopDecls/finalizer in reviewed generator", "pinned aeson aab7b5a; th-abstraction; template-haskell; source types and JSON instances", dependent, "BLOCKED for generic text replay; exact AST name/unit mapping required")
    if "pure []" in code:
        return ("pure []", "Empty declaration splice establishes declaration-group boundary", "template-haskell/base", "Platform-independent but affects reify staging", "Do not remove until all dependent splices replay with same groups")
    if "gitCommit" in code:
        return ("gitCommit", "runIO invokes git rev-parse and checks HEAD/reflog files; addDependentFile when present", "SimplexMQ GitCommit; system process/git", "Build environment dependent", "Conditional: pin source commit and capture IO result")
    if "lift" in code:
        return ("lift", "Lift decoded value into AST; nested embedding separately listed", "template-haskell/base; file-embed and Text in enclosing expression", "Depends on exact embedded bytes", "Conditional: raw AST and source byte equality")
    return ("unclassified generator", "Requires source review", "Unresolved", "Unresolved", "BLOCKED")


def walk(node):
    if node.type in KINDS:
        # A top_splice is a wrapper around one splice; nested splices still count.
        if not (node.type == "splice" and node.parent and node.parent.type == "top_splice"):
                yield node
    for child in node.named_children:
        yield from walk(child)


def kind_name(node):
    if node.type == "top_splice":
        return "declaration"
    if node.type == "splice":
        context = node.parent.type if node.parent else ""
        if context in {"type", "signature", "type_application"}:
            return "type splice"
        if "pattern" in context:
            return "pattern splice"
        return "expression splice"
    return node.type


ap = argparse.ArgumentParser()
ap.add_argument("--output", type=Path, required=True)
ap.add_argument("roots", nargs="+", help="label=source directory")
args = ap.parse_args()
counts = Counter()
parse_errors = []
columns = ["repository", "file", "line", "end_line", "kind", "ast_parent", "generator", "effects", "dependency", "platform", "safe_pregeneration", "source"]
with args.output.open("w", encoding="utf-8-sig", newline="") as file:
    writer = csv.writer(file)
    writer.writerow(columns)
    for spec in args.roots:
        label, folder = spec.split("=", 1)
        root = Path(folder)
        for path in sorted(root.rglob("*.hs")):
            source = path.read_bytes()
            tree = parser.parse(source)
            if tree.root_node.has_error:
                parse_errors.append((label, str(path.relative_to(root))))
            for node in walk(tree.root_node):
                code = source[node.start_byte:node.end_byte].decode("utf-8", errors="replace")
                kind = kind_name(node)
                counts[(label, kind)] += 1
                writer.writerow([label, path.relative_to(root).as_posix(), node.start_point.row + 1, node.end_point.row + 1, kind, node.parent.type if node.parent else "", *behavior(node.type, code), code])
            # The grammar represents alternate CPP bodies as an opaque cpp node.
            # Reparse each actual quasiquote in those bodies as a Haskell expression,
            # retaining its original file location and conditional status.
            covered = [(node.start_byte, node.end_byte) for node in walk(tree.root_node)]
            for match in re.finditer(rb"\[[A-Za-z_][A-Za-z_0-9]*\|.*?\|\]", source, re.S):
                if any(start <= match.start() < end for start, end in covered):
                    continue
                leaf = tree.root_node.descendant_for_byte_range(match.start(), match.start() + 4)
                ancestors = []
                while leaf is not None:
                    ancestors.append(leaf.type)
                    leaf = leaf.parent
                if "cpp" not in ancestors:
                    continue
                isolated = parser.parse(b"module CppAlternate where\nx = " + match.group() + b"\n")
                quotes = [node for node in walk(isolated.root_node) if node.type == "quasiquote"]
                if isolated.root_node.has_error or len(quotes) != 1:
                    raise ValueError(f"Could not reparse CPP quote in {path}")
                code = match.group().decode("utf-8")
                counts[(label, "quasiquote (CPP alternate)")] += 1
                writer.writerow([label, path.relative_to(root).as_posix(), source[:match.start()].count(b"\n") + 1, source[:match.end()].count(b"\n") + 1, "quasiquote (CPP alternate)", "cpp/expression", *behavior("quasiquote", code), code])
for (label, kind), count in sorted(counts.items()):
    print(f"{label}: {kind}: {count}")
print(f"Files with parser errors (often CPP or extensions): {len(parse_errors)}")
for label, path in parse_errors:
    print(f"PARSE_WARNING {label}/{path}")
