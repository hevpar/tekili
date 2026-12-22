{-# LANGUAGE TemplateHaskell #-}
module EmbedCapture (capture) where

import qualified Data.ByteString as B
import qualified Data.ByteString.Internal as BI
import Data.ByteString.Unsafe (unsafePackAddressLen)
import Language.Haskell.TH
import Language.Haskell.TH.Syntax (Bytes (..))
import System.IO.Unsafe (unsafePerformIO)

-- Accept only the exact file-embed 0.0.15.0 AST and reject every other shape.
-- GHC 9.6.3 pretty prints BytesPrimL as "<binary data>", so extract its
-- actual bytes and re-express only that literal as the same Addr# bytes.
capture :: FilePath -> Q Exp -> Q Exp
capture label action = do
  ast <- action
  case ast of
    AppE (VarE io) (AppE (AppE (VarE pack) (LitE (IntegerL len))) (LitE (BytesPrimL bytes)))
      | io == 'unsafePerformIO && pack == 'unsafePackAddressLen
        && len == toInteger (bytesSize bytes) -> do
          let raw = BI.fromForeignPtr (bytesPtr bytes) (fromIntegral $ bytesOffset bytes) (fromIntegral $ bytesSize bytes)
              transfer = AppE (VarE io) (AppE (AppE (VarE pack) (LitE (IntegerL len))) (LitE (StringPrimL (B.unpack raw))))
          runIO $ do
            B.writeFile (label ++ ".raw") raw
            writeFile (label ++ ".names.txt") (show (namePackage io, nameModule io, namePackage pack, nameModule pack, len))
            writeFile (label ++ ".original-pprint.txt") (pprint ast)
            writeFile (label ++ ".generated-expr.hs") (pprint transfer)
          pure ast
    _ -> fail ("Unexpected file-embed AST; refusing to generate replacement: " ++ pprint ast)
