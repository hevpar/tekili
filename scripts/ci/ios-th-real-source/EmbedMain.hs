module Main where

import qualified Data.ByteString as B
import qualified NativeEmbed as N
import qualified GeneratedEmbed as G
import Control.Monad (unless)

check :: FilePath -> B.ByteString -> B.ByteString -> B.ByteString -> IO ()
check path original captured generated = do
  expected <- B.readFile path
  unless (expected == original && original == captured && captured == generated) $
    fail ("Binary mismatch: " ++ path)
  putStrLn ("PASS byte-for-byte " ++ path ++ " length=" ++ show (B.length expected))

main :: IO ()
main = do
  check "src/Simplex/Chat/Image/DisplayP3-v4.icc" N.displayP3 N.capturedP3 G.displayP3
  check "all-bytes.bin" N.allBytes N.capturedAll G.allBytes
  check "empty.bin" N.emptyBytes N.capturedEmpty G.emptyBytes
