{-# LANGUAGE OverloadedStrings #-}
{-# LANGUAGE TemplateHaskell #-}
module Main where

import qualified Data.Aeson as J
import qualified Data.Aeson.TH as JQ
import qualified Data.Aeson.Types as JT
import qualified Data.Aeson.Encoding as JE
import Data.Time.Clock (UTCTime)
import Data.Text (Text)
import Control.Monad (unless)
import RealBadgeOffer
import RealBadgeOptions

-- Execute the same Aeson expression-generating operations as the custom
-- instances in Badges.Service, using the extracted real BadgeOffer type.
$(pure [])
expressionJSON :: BadgeOffer -> J.Value
expressionJSON = $(JQ.mkToJSON defaultJSON ''BadgeOffer)
expressionEncoding :: BadgeOffer -> J.Encoding
expressionEncoding = $(JQ.mkToEncoding defaultJSON ''BadgeOffer)
expressionParse :: J.Value -> JT.Parser BadgeOffer
expressionParse = $(JQ.mkParseJSON defaultJSON ''BadgeOffer)

check :: BadgeOffer -> J.Value -> IO ()
check value expected = do
  unless (J.toJSON value == expected && expressionJSON value == expected) $ fail "JSON value mismatch"
  unless (J.encode value == JE.encodingToLazyByteString (expressionEncoding value)) $ fail "Encoding bytes mismatch"
  case (JT.parseEither J.parseJSON expected, JT.parseEither expressionParse expected) of
    (Right a, Right b) | J.toJSON (a :: BadgeOffer) == expected && J.toJSON b == expected -> pure ()
    _ -> fail "JSON roundtrip mismatch"
  print (J.encode value)

main :: IO ()
main = do
  let time = read "2026-01-02 03:04:05 UTC" :: UTCTime
      offer1 = BadgeOffer (BadgeOfferId "one") Nothing 1 (ODFreeMonths 2) BISActive time
      offer2 = BadgeOffer (BadgeOfferId "two") (Just (BadgePriceId "p1")) 12 (ODDiscount 25) BISDeprecated time
      expected1 = J.object ["offerId" J..= ("one" :: Text), "months" J..= (1 :: Int), "discount" J..= J.object ["type" J..= ("freeMonths" :: Text), "freeMonths" J..= (2 :: Int)], "status" J..= ("active" :: Text), "createdAt" J..= time]
      expected2 = J.object ["offerId" J..= ("two" :: Text), "priceId" J..= ("p1" :: Text), "months" J..= (12 :: Int), "discount" J..= J.object ["type" J..= ("discount" :: Text), "discount" J..= (25 :: Int)], "status" J..= ("deprecated" :: Text), "createdAt" J..= time]
  check offer1 expected1
  check offer2 expected2
  let invalid = [J.Null, J.object [], J.object ["offerId" J..= ("bad" :: Text)]]
  mapM_ (\v -> case (JT.parseEither J.parseJSON v :: Either String BadgeOffer, JT.parseEither expressionParse v) of
      (Left _, Left _) -> pure ()
      _ -> fail "Invalid JSON was accepted") invalid
  putStrLn "PASS real BadgeOffer declaration and matching Aeson expression encoding/decoding vectors, including invalid input"
