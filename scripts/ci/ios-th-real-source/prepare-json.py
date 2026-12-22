"""Extract exact selected real declarations/options/splices into a test-only package."""
import sys
from pathlib import Path

repo, mq, dest = map(Path, sys.argv[1:])
dest.mkdir(parents=True, exist_ok=True)
types = (repo / "src/Simplex/Chat/Badges/Types.hs").read_text(encoding="utf-8")
service = (repo / "src/Simplex/Chat/Badges/Service.hs").read_text(encoding="utf-8")
parsers = (mq / "src/Simplex/Messaging/Parsers.hs").read_text(encoding="utf-8")


def between(source, first, last):
    assert source.count(first) == 1 and source.count(last) == 1, (first, last)
    return source[source.index(first):source.index(last, source.index(first) + len(first))].rstrip()


def one_line(source, text):
    assert text in source.splitlines(), text
    return text


header = """{-# LANGUAGE DerivingStrategies #-}
{-# LANGUAGE DuplicateRecordFields #-}
{-# LANGUAGE GeneralizedNewtypeDeriving #-}
{-# LANGUAGE PatternSynonyms #-}
{-# LANGUAGE OverloadedStrings #-}
{-# LANGUAGE TemplateHaskell #-}
module RealBadgeOffer where
import Data.Aeson (FromJSON, ToJSON)
import qualified Data.Aeson as J
import qualified Data.Aeson.TH as JQ
import Data.Text (Text)
import Data.Time.Clock (UTCTime)
import Data.Word (Word8)
import RealBadgeOptions
"""
options = "\n\n".join([
    between(parsers, "fstToLower ::", "-- used in platform-specific encoding"),
    between(parsers, "taggedObjectJSON ::", "-- used in platform independent encoding"),
    between(parsers, "defaultJSON ::", "textP ::"),
])
options_header = """{-# LANGUAGE PatternSynonyms #-}
{-# LANGUAGE OverloadedStrings #-}
module RealBadgeOptions where
import qualified Data.Aeson as J
import Data.Char (toLower)
import Data.String (IsString)
"""
(dest / "RealBadgeOptions.hs").write_text(options_header + options + "\n", encoding="utf-8")
body = "\n\n".join([
    between(types, "newtype BadgePriceId", "-- unconfirmed draft\ndata BadgePurchaseStatus"),
    between(service, "data BadgeOffer =", "data BadgeStatement ="),
])
splices = "\n".join([
    one_line(types, "$(JQ.deriveJSON (enumJSON $ dropPrefix \"BIS\") ''BadgeItemStatus)"),
    one_line(types, "$(JQ.deriveJSON (taggedObjectJSON $ dropPrefix \"OD\") ''OfferDiscount)"),
    one_line(service, "$(JQ.deriveJSON defaultJSON ''BadgeOffer)"),
])
(dest / "RealBadgeOffer.hs").write_text(header + body + "\n\n" + splices + "\n", encoding="utf-8")
(dest / "declarations-prefix.hs").write_text(header + body + "\n\n", encoding="utf-8")
