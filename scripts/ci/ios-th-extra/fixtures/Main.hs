{-# LANGUAGE TemplateHaskell #-}
{-# LANGUAGE QuasiQuotes #-}
module Main where
import Control.Monad (unless)
import qualified Data.ByteString as B
import qualified Data.Text as T
import qualified Data.Text.IO as T
import Database.SQLite.Simple.Types (Query(..))
import Database.SQLite.Simple.QQ (sql)
import Text.RawString.QQ (r)
import Data.FileEmbed (embedFile)
sqlFixture :: Query
sqlFixture = [sql|
ALTER TABLE chat_items ADD COLUMN item_live INTEGER;
|]
rawFixture :: String
rawFixture = [r|
ALTER TABLE user_contact_links ADD COLUMN short_link_contact BYTEA;
ALTER TABLE connections ADD COLUMN short_link_inv BYTEA;
ALTER TABLE connections ADD COLUMN via_short_link_contact BYTEA;
|]
displayP3 :: B.ByteString
displayP3 = $(embedFile "src/Simplex/Chat/Image/DisplayP3-v4.icc")
main :: IO ()
main = do
  sqlExpected <- T.readFile "migration.sql"
  rawExpected <- readFile "raw.txt"
  bytes <- B.readFile "src/Simplex/Chat/Image/DisplayP3-v4.icc"
  unless (fromQuery sqlFixture == sqlExpected) (fail "SQLite SQL changed")
  unless (rawFixture == rawExpected) (fail "Raw string changed")
  unless (displayP3 == bytes) (fail "Embedded ICC changed")
  putStrLn ("PASS actual SQL query and raw string; ICC bytes=" ++ show (B.length bytes))
