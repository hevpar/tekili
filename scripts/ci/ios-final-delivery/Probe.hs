{-# LANGUAGE ForeignFunctionInterface #-}
module Probe where

import Foreign.C.Types (CInt (..))

foreign export ccall "tekili_probe_add" probeAdd :: CInt -> CInt -> CInt

probeAdd :: CInt -> CInt -> CInt
probeAdd a b = a + b
