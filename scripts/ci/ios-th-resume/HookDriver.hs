{-# LANGUAGE ScopedTypeVariables #-}
module Main where

import Control.Monad (unless, forM)
import Data.Data (Data, cast, gmapM, gmapQ)
import Data.Functor.Identity (runIdentity)
import qualified Data.Map.Strict as M
import qualified Language.Haskell.TH.Syntax as TH
import Control.Monad.IO.Class (liftIO)
import Data.Binary (Binary, decodeOrFail)
import qualified Data.ByteString.Lazy as B
import GHC
import GHC.Data.FastString (unpackFS)
import GHC.Driver.Env (HscEnv(..))
import GHC.Driver.Hooks (runMetaHook)
import GHC.Driver.Plugins (PluginWithArgs(..), StaticPlugin(..), Plugins(..), defaultPlugin, Plugin(..))
import GHC.Hs.Expr (HsExpr(..), HsUntypedSpliceResult(..), ThModFinalizers(..))
import Data.IORef (IORef, newIORef, readIORef, modifyIORef')
import GHC.Driver.Session (GeneralFlag(Opt_EnableThSpliceWarnings))

import GHC.Tc.Gen.Splice ()
import GHC.Tc.Types (TcM)
import GHC.Tc.Utils.Monad (goptM, recordThSpliceUse, failIfErrsM)
import GHC.Parser.Annotation (locA)
import GHC.ThToHs (convertToHsDecls, convertToHsExpr)
import GHC.Types.Basic (Origin(..))
import GHC.Types.Meta (MetaRequest(..), MetaHook)
import GHC.Types.SrcLoc
import GHCi.TH.Binary ()
import System.Environment (getArgs, getEnv)
import System.FilePath (takeFileName)
import System.Exit (exitFailure)
import System.IO (hSetBuffering, BufferMode(LineBuffering), stdout, stderr)

allNames :: Data a => a -> [TH.Name]
allNames value = maybe [] pure (cast value) ++ concat (gmapQ allNames value)

mapNames :: Data a => M.Map TH.Name TH.Name -> a -> a
mapNames mapping value = case cast value of
  Just name -> case cast (M.findWithDefault name name mapping) of
    Just result -> result
    Nothing -> error "Name cast invariant"
  Nothing -> gmapPure value
  where
    gmapPure x = runIdentity (gmapM (pure . mapNames mapping) x)

-- The only accepted globals are the actual fixture units. Wired-in names
-- are left to the target compiler; other names are rebound to real units.
packet :: (Binary a, Data a) => FilePath -> TcM a
packet file = do
  bytes <- liftIO $ B.readFile file
  aesonUnit <- liftIO (getEnv "TEKILI_TARGET_AESON_UNIT")
  textUnit <- liftIO (getEnv "TEKILI_TARGET_TEXT_UNIT")
  ast <- case decodeOrFail bytes of
    Right (remaining, _, result) | B.null remaining -> pure result
    _ -> fail ("Invalid captured AST: " ++ file)
  let originals = M.keys (M.fromList [(n, ()) | n <- allNames ast])
  pairs <- forM originals $ \name@(TH.Name occ flavour) -> do
    target <- case flavour of
      TH.NameG ns (TH.PkgName pkg) modu -> do
        mapped <- case pkg of
          "aeson-2.2.1.0-inplace" -> pure aesonUnit
          "text-2.0.2" -> pure textUnit
          "base" -> pure pkg
          "ghc-prim" -> pure pkg
          "main" -> pure pkg
          _ -> fail ("Unexpected host package: " ++ pkg)
        pure (TH.Name occ (TH.NameG ns (TH.PkgName mapped) modu))
      TH.NameU _ -> TH.qNewName (TH.nameBase name)
      _ -> fail ("Unmapped lexical or qualified TH name: " ++ show name)
    pure (name, target)
  pure (mapNames (M.fromList pairs) ast)

type Shape = [(String, [(String, String)])]

typeShape :: TH.Type -> String
typeShape (TH.ConT n) = TH.nameBase n
typeShape (TH.AppT f x) = typeShape f ++ " " ++ typeShape x
typeShape t = "unexpected:" ++ show t

checkReify :: String -> Shape -> TcM ()
checkReify name expected = do
  found <- TH.qLookupName True name
  n <- maybe (fail ("Target type is not in scope: " ++ name)) pure found
  info <- TH.qReify n
  let conShape (TH.NormalC c fields) = (TH.nameBase c, [("", typeShape t) | (_, t) <- fields])
      conShape (TH.RecC c fields) = (TH.nameBase c, [(TH.nameBase f, typeShape t) | (f, _, t) <- fields])
      conShape c = ("unexpected:" ++ show c, [])
  case info of
    TH.TyConI (TH.DataD _ _ _ _ constructors _) ->
      unless (map conShape constructors == expected) $
        fail ("Target reify differs for " ++ name ++ ": " ++ show (map conShape constructors))
    _ -> fail ("Unexpected target reify result: " ++ show info)
  liftIO (putStrLn ("TARGET_REIFY_SHAPE_OK " ++ name))

badgeShape :: Shape
badgeShape = [("BadgeOffer", [("offerId", "BadgeOfferId"), ("priceId", "Maybe BadgePriceId"),
  ("months", "Word8"), ("discount", "OfferDiscount"), ("status", "BadgeItemStatus"), ("createdAt", "UTCTime")])]
replay :: MetaHook TcM
replay req expr = do
  recordThSpliceUse
  failIfErrsM
  let span' = locA (getLoc expr)
  liftIO (putStrLn ("HOOK_LOCATION " ++ show span'))
  warn <- goptM Opt_EnableThSpliceWarnings
  let origin = if warn then FromSource else Generated
  case span' of
    RealSrcSpan s _ -> do
      let file = takeFileName (unpackFS (srcSpanFile s))
          line = srcSpanStartLine s
          dec fp k = do
            ds <- packet fp
            case convertToHsDecls origin span' ds of
              Right value -> liftIO (putStrLn ("HOOK_AST_DECODE " ++ fp)) >> pure (k value)
              Left _ -> fail ("GHC AST declaration conversion failed: " ++ fp)
          exp' fp k = do
            e <- packet fp
            case convertToHsExpr origin span' e of
              Right value -> liftIO (putStrLn ("HOOK_AST_DECODE " ++ fp)) >> pure (k value)
              Left _ -> fail ("GHC AST expression conversion failed: " ++ fp)
      case (file,line,req) of
        ("RealBadgeOffer.hs",46,MetaD k) -> checkReify "BadgeItemStatus" [("BISActive", []), ("BISDeprecated", []), ("BISDisabled", [])] >> dec "badge-status.ast" k
        ("RealBadgeOffer.hs",47,MetaD k) -> checkReify "OfferDiscount" [("ODFreeMonths", [("freeMonths", "Word8")]), ("ODDiscount", [("discount", "Word8")])] >> dec "badge-discount.ast" k
        ("RealBadgeOffer.hs",48,MetaD k) -> checkReify "BadgeOffer" badgeShape >> dec "badge-offer.ast" k
        ("Main.hs",17,MetaD k) -> pure (k []) -- exact verified fixture: $(pure [])
        ("Main.hs",19,MetaE k) -> checkReify "BadgeOffer" badgeShape >> exp' "badge-tojson.ast" k
        ("Main.hs",21,MetaE k) -> checkReify "BadgeOffer" badgeShape >> exp' "badge-toencoding.ast" k
        ("Main.hs",23,MetaE k) -> checkReify "BadgeOffer" badgeShape >> exp' "badge-parsejson.ast" k
        _ -> fail ("Unexpected splice location/kind: " ++ file ++ ":" ++ show line)
    _ -> fail "No real source location for splice"

-- GHC 9.6.3 tcExpr queues even ThModFinalizers [], and the module
-- finalizer drain then asks for an interpreter before inspecting the list.
-- For this closed fixture only, remove wrappers with literally zero refs.
-- Preserve no hidden effects: nonempty finalizers cause a hard failure.
stripEmptyFinalizerSplices :: Data a => IORef Int -> a -> TcM a
stripEmptyFinalizerSplices count value =
  case cast value :: Maybe (HsExpr GhcRn) of
    Just (HsUntypedSplice (HsUntypedSpliceTop (ThModFinalizers []) expression) _) -> do
      liftIO (modifyIORef' count (+ 1))
      result <- stripEmptyFinalizerSplices count expression
      maybe (fail "Renamed expression cast invariant") pure (cast result)
    Just (HsUntypedSplice (HsUntypedSpliceTop (ThModFinalizers (_ : _)) _) _) ->
      fail "Unexpected nonempty splice finalizers; cannot replay"
    _ -> case cast value :: Maybe ThModFinalizers of
      Just (ThModFinalizers []) -> pure value
      Just (ThModFinalizers (_ : _)) -> fail "Unexpected finalizer reference in renamed AST"
      Nothing -> gmapM (stripEmptyFinalizerSplices count) value

emptyFinalizerPlugin :: IORef Int -> StaticPlugin
emptyFinalizerPlugin count = StaticPlugin (PluginWithArgs
  (defaultPlugin { renamedResultAction = \_ env decls -> do
      checked <- stripEmptyFinalizerSplices count decls
      pure (env, checked) }) [])
main :: IO ()
main = do
  hSetBuffering stdout LineBuffering
  hSetBuffering stderr LineBuffering
  libdir:arguments <- getArgs
  count <- newIORef 0
  result <- runGhc (Just libdir) $ do
    flags <- getSessionDynFlags
    env0 <- getSession
    (flags', rest, _) <- parseDynamicFlags (hsc_logger env0) flags (map noLoc arguments)
    unless (null rest) (liftIO (fail "Unexpected arguments"))
    _ <- setSessionDynFlags flags'
    env <- getSession
    setSession env { hsc_hooks = (hsc_hooks env) {runMetaHook = Just replay},
                     hsc_plugins = (hsc_plugins env) {staticPlugins = [emptyFinalizerPlugin count]} }
    target <- guessTarget "Main.hs" Nothing Nothing
    setTargets [target]
    load LoadAllTargets
  case result of
    Succeeded -> do
      n <- readIORef count
      unless (n == 3) (fail ("Expected exactly three empty expression splice wrappers, got " ++ show n))
      putStrLn ("EMPTY_FINALIZER_WRAPPERS_VERIFIED " ++ show n)
    Failed -> exitFailure
