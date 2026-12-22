{-# LANGUAGE TemplateHaskell #-}
module HostProbe where

import Language.Haskell.TH
import System.Environment (getEnv)
import Text.Read (readMaybe)

data ProbeShape = One | Two | Three

$(do
    TyConI (DataD _ _ _ _ constructors _) <- reify ''ProbeShape
    input <- runIO (getEnv "TEKILI_TH_INPUT")
    value <- maybe (fail "Invalid splice input") pure (readMaybe input :: Maybe Integer)
    let result = value + fromIntegral (length constructors)
        name = mkName "generatedValue"
    runIO (putStrLn ("TÊKILÎ real host splice ran: " ++ show result))
    pure [SigD name (ConT (mkName "Int")), ValD (VarP name) (NormalB (LitE (IntegerL result))) []])
