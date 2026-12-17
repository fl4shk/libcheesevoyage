package libcheesevoyage.bus.lcvBus

import spinal.core._
import spinal.core.formal._
import spinal.core.sim._
import spinal.lib._
import spinal.lib.misc.pipeline._

//case class LcvBusMesiConfig(
//  numCpus: Int,
//) {
//}

//object LcvBusMesiMsg
//extends SpinalEnum(defaultEncoding=binaryOneHot) {
//}

//object LcvMesiState extends SpinalEnum(defaultEncoding=binarySequential) {
//  val
//    M,  // Modified (M) - Core has modified data; not yet written back
//        // (multicore "dirty")
//    E,  // Exclusive (E) - Cache line is the same as main memory and is the
//        // only cached copy
//    S,  // Shared (S) - Same as main memory but copies may exist in other
//        // caches
//    I   // Invalid (I) - Line data is not valid (as in simple cache)
//    = newElement();
//}

sealed trait LcvCacheKind
object LcvCacheKind {
  case object I extends LcvCacheKind
  case object D extends LcvCacheKind
  //case object Tlb extends LcvCacheKind
  case object Shared extends LcvCacheKind
}

//sealed trait LcvBusByteEnKind
//object LcvBusByteEnKind {
//  case class ArbitraryByteEn(
//  ) extends LcvBusByteEnKind {
//    // like BRAM
//  }
//  case class ConsecutiveByteEn(
//  ) extends LcvBusByteEnKind {
//    // like SDRAM
//  }
//  case class ByteSize(
//  ) extends LcvBusByteEnKind {
//    // CPU-style loads/stores stuff
//  }
//}
sealed trait LcvBusBurstKind
object LcvBusBurstKind {
  case object Linear extends LcvBusBurstKind
  case object Circular extends LcvBusBurstKind
  case object NoBurst extends LcvBusBurstKind
}

case class LcvBusMainConfig(
  dataWidth: Int,
  addrWidth: Int,
  //burstSizeWidth: Int,
  //burstCntWidth: Int,//Option[Int],
  //alwaysDoBurst: Boolean,
  //allowBurst: Boolean,
  burstKind: LcvBusBurstKind,
  burstAlwaysMaxSize: Boolean,
  srcWidth: Int, //Option[Int],
  haveByteEn: Boolean,
  keepByteSize: Boolean,
  //d2hErrorWidth: Int=1,
  optTxnCntWidth: Option[Int]=None,
) {
  def mkCopyWithNewDataWidth(
    dataWidth: Int,
  ): LcvBusMainConfig = (
    LcvBusMainConfig(
      dataWidth=dataWidth,
      addrWidth=this.addrWidth,
      //allowBurst=this.allowBurst,
      burstKind=this.burstKind,
      burstAlwaysMaxSize=this.burstAlwaysMaxSize,
      srcWidth=this.srcWidth,
      haveByteEn=this.haveByteEn,
      keepByteSize=this.keepByteSize,
      optTxnCntWidth=this.optTxnCntWidth,
    )
  )
  def mkCopyWithTxnCnt(
    txnCntWidth: Int,
  ): LcvBusMainConfig = (
    LcvBusMainConfig(
      dataWidth=this.dataWidth,
      addrWidth=this.addrWidth,
      burstKind=this.burstKind,
      burstAlwaysMaxSize=this.burstAlwaysMaxSize,
      srcWidth=this.srcWidth,
      haveByteEn=this.haveByteEn,
      keepByteSize=this.keepByteSize,
      optTxnCntWidth=Some(txnCntWidth),
    )
  )
  def mkCopyWithByteEn(
    optKeepByteSize: Option[Boolean]=None,
  ): LcvBusMainConfig = (
    LcvBusMainConfig(
      dataWidth=this.dataWidth,
      addrWidth=this.addrWidth,
      burstKind=this.burstKind,
      burstAlwaysMaxSize=this.burstAlwaysMaxSize,
      srcWidth=this.srcWidth,
      haveByteEn=true,
      keepByteSize=(
        optKeepByteSize match {
          case Some(keepByteSize) => {
            keepByteSize
          }
          case None => {
            this.keepByteSize
          }
        }
      ),
      optTxnCntWidth=this.optTxnCntWidth,
    )
  )
  def mkCopyWithoutByteEn(
    optKeepByteSize: Option[Boolean]=None,
  ): LcvBusMainConfig = (
    LcvBusMainConfig(
      dataWidth=this.dataWidth,
      addrWidth=this.addrWidth,
      burstKind=this.burstKind,
      burstAlwaysMaxSize=this.burstAlwaysMaxSize,
      srcWidth=this.srcWidth,
      haveByteEn=false,
      keepByteSize=(
        optKeepByteSize match {
          case Some(keepByteSize) => {
            keepByteSize
          }
          case None => {
            this.keepByteSize
          }
        }
      ),
      optTxnCntWidth=this.optTxnCntWidth,
    )
  )
  def mkCopyWithAllowingBurst(
    burstKind: LcvBusBurstKind
  ): LcvBusMainConfig = (
    LcvBusMainConfig(
      dataWidth=this.dataWidth,
      addrWidth=this.addrWidth,
      //allowBurst=true,
      burstKind=burstKind,
      burstAlwaysMaxSize=this.burstAlwaysMaxSize,
      srcWidth=this.srcWidth,
      haveByteEn=this.haveByteEn,
      keepByteSize=this.keepByteSize,
      optTxnCntWidth=this.optTxnCntWidth,
    )
  )
  def mkCopyWithoutAllowingBurst(): LcvBusMainConfig = (
    LcvBusMainConfig(
      dataWidth=this.dataWidth,
      addrWidth=this.addrWidth,
      //allowBurst=false,
      burstKind=LcvBusBurstKind.NoBurst,
      burstAlwaysMaxSize=false,
      srcWidth=this.srcWidth,
      haveByteEn=this.haveByteEn,
      keepByteSize=this.keepByteSize,
      optTxnCntWidth=this.optTxnCntWidth,
    )
  )

  val burstCntMaxNumBytes = (
    // DEBUG: try 32 bytes instead
    //64
    32
  )
  val burstCntWidth = log2Up(burstCntMaxNumBytes / (dataWidth / 8))
  val burstCntLshift = log2Up(dataWidth / 8)
  if (
    //!allowBurst
    burstKind == LcvBusBurstKind.NoBurst
  ) {
    require(!burstAlwaysMaxSize)
  }
}

case class LcvBusCacheConfig(
  //level: Int, 
  //isIcache: Boolean,
  kind: LcvCacheKind,
  lineSizeBytes: Int,
  depthWords: Int, // this is in number of words per way
  //numCpus: Int,
  numWays: Int=2,
  lineWordMemRamStyleAltera: String=(
    //"MLAB"
    "no_rw_check, M10K"
    //"M10K"
  ),
  lineWordMemRamStyleXilinx: String=(
    //"auto"
    //"distributed"
    "block"
    //"ultra"
  ),
  lineAttrsMemRamStyleAltera: String=(
    //"MLAB"
    "no_rw_check, MLAB"
    //"no_rw_check, M10K"
    //"M10K"
  ),
  lineAttrsMemRamStyleXilinx: String=(
    //"auto"
    "distributed"
    //"block"
    //"ultra"
  ),
  optMainAddrWidth: Option[Int]=(
    None
  ),
  //optImplRamOptRdExtraLatency: Int=(
  //  0
  //),
  optImplRamOptWrHistLength: Int=(
    //2//1//2//1//2//3
    1//0
  ),
  //optHiBusBurstKind: LcvBusBurstKind=(
  //  LcvBusBurstKind.Linear
  //),
  //private[libcheesevoyage] var busCfg: LcvBusConfig=null,
  private[libcheesevoyage] var busMainCfg: LcvBusMainConfig=null
) {
  require(
    numWays > 0
  )
  //private[libcheesevoyage] var busMainCfg: LcvBusMainConfig = 
  def seqlockWidth = 32
  def seqlockGlobalCntWidth = 41
  //def busMainCfg = busCfg.mainCfg
  //def busMesiCfg = busCfg.mesiCfg

  def wordWidth = busMainCfg.dataWidth
  def addrWidth = (
    //busMainCfg.addrWidth
    optMainAddrWidth match {
      case Some(mainAddrWidth) => {
        mainAddrWidth
      }
      case None => {
        busMainCfg.addrWidth
      }
    }
  )
  //def coherent: Boolean = (numCpus > 1)
  def myLineWordRamSingleWordAddrRshift = log2Up(wordSizeBytes)
  def myLineWordRamFullLineAddrRshift = log2Up(lineSizeBytes)
  def myLineWordRamArrFromBusAddrRange = (
    myLineWordRamFullLineAddrRshift - 1,
    myLineWordRamSingleWordAddrRshift,
  )
  def myLineAttrsRamAddrRshift = log2Up(lineSizeBytes)

  def convBusAddrToWordWithinLineIdx(
    someBusAddr: UInt
  ): UInt = {
    someBusAddr(
      someBusAddr.high downto myLineWordRamSingleWordAddrRshift
    ).resize(log2Up(lineSizeWords))
  }
  def convBusAddrToWordIdx(
    someBusAddr: UInt
  ): UInt = {
    someBusAddr(
      someBusAddr.high downto myLineWordRamSingleWordAddrRshift
    ).resize(log2Up(depthWords))
  }
  def convBusAddrToLineIdx(
    someBusAddr: UInt
  ): UInt = {
    someBusAddr(
      someBusAddr.high downto myLineWordRamFullLineAddrRshift
    ).resize(log2Up(depthLines))
  }

  private[libcheesevoyage] def doRequires() {
    //require(numCpus >= 1)

    require(
      busMainCfg.dataWidth == (1 << log2Up(busMainCfg.dataWidth)),
      s"busMainCfg.dataWidth: need power of two: "
      + s"${busMainCfg.dataWidth} "
      + s"!= ${(1 << log2Up(busMainCfg.dataWidth))}"
    )
    require(
      busMainCfg.dataWidth == (busMainCfg.dataWidth / 8).toInt * 8,
      s"busMainCfg.dataWidth: need multiple of 8: "
      + s"${busMainCfg.dataWidth} "
      + s"!= ${(busMainCfg.dataWidth / 8).toInt * 8}"
    )
    require(
      busMainCfg.addrWidth == (1 << log2Up(busMainCfg.addrWidth)),
      s"busMainCfg.addrWidth: need power of two: "
      + s"${busMainCfg.addrWidth} "
      + s"!= ${(1 << log2Up(busMainCfg.addrWidth))}"
    )
    require(
      busMainCfg.addrWidth == (busMainCfg.addrWidth / 8).toInt * 8,
      s"busMainCfg.addrWidth: need multiple of 8: "
      + s"${busMainCfg.addrWidth} "
      + s"!= ${(busMainCfg.addrWidth / 8).toInt * 8}"
    )
    require(
      wordWidth == (1 << log2Up(wordWidth)),
      s"wordWidth: need power of two: "
      + s"${wordWidth} != ${(1 << log2Up(wordWidth))}"
    )
    require(
      wordWidth == (wordWidth / 8).toInt * 8,
      s"wordWidth: need multiple of 8: "
      + s"${wordWidth} != ${(wordWidth / 8).toInt * 8}"
    )
    require(
      lineSizeBytes == (1 << log2Up(lineSizeBytes)),
      s"lineSizeBytes: need power of two: "
      + s"${lineSizeBytes} != ${(1 << log2Up(lineSizeBytes))}"
    )
    require(
      depthWords == (1 << log2Up(depthWords)),
      s"depthWords: need power of two: "
      + s"${depthWords} != ${(1 << log2Up(depthWords))}"
    )
  }
  //--------
  def wordSizeBytes = wordWidth / 8
  def lineSizeWords = (
    lineSizeBytes / wordSizeBytes
  )
  def myConvBusAddrToLineWordAddrRange = (
    log2Up(lineSizeBytes) - 1
    downto log2Up(wordSizeBytes)
  )
  def depthBytes = depthWords * wordSizeBytes
  def depthLines = (
    // this is the number of cache lines
    depthBytes / lineSizeBytes
  )
  def tagWidth = (
    //addrWidth - log2Up(depthBytes)
    //tag bits = addr bits - index bits - offset bits
    //index bits = log2(lines)
    //offset bits = log2(words per line)
    //(assuming your addresses are word-based ofc) (edited)
    //addrWidth - log2Up(depthLines) - log2Up(lineSizeWords) - 1
    addrWidth - log2Up(depthBytes) - 1
  )
  def tagRange = addrWidth - 2 downto (addrWidth - 1 - tagWidth)
  def nonCachedRange = addrWidth - 1 downto addrWidth - 1
  def fullSetWidth = addrWidth - tagWidth - 1
  def mySetRangeHi = addrWidth - 1 - tagWidth - 1
  def mySetRangeLo = log2Up(lineSizeBytes)
  def setRange = mySetRangeHi downto mySetRangeLo
  def cachedRangeNonLine = (
    addrWidth - 2
    downto mySetRangeLo
  )
}

case class LcvBusConfig(
  mainCfg: LcvBusMainConfig,
  //mesiCfg: LcvBusMesiConfig,
  var cacheCfg: Option[LcvBusCacheConfig]=None,
) {
  def dataWidth = mainCfg.dataWidth
  def addrWidth = mainCfg.addrWidth
  //def burstSizeWidth = mainCfg.burstSizeWidth
  //def allowBurst = mainCfg.allowBurst
  def burstKind = mainCfg.burstKind
  def burstCntMaxNumBytes = mainCfg.burstCntMaxNumBytes
  def burstCntWidth = mainCfg.burstCntWidth
  def burstCntLshift = mainCfg.burstCntLshift
  def maxBurstSizeMinus1 = (
    (1 << burstCntWidth) - 1
  )
  def haveByteEn = mainCfg.haveByteEn
  def keepByteSize = mainCfg.keepByteSize
  def optTxnCntWidth = mainCfg.optTxnCntWidth

  def prefetchAddrIncrStartIdx = burstCntWidth + log2Up(dataWidth / 8)

  //def prefetchAddr(
  //  someAddr: UInt,
  //) = {
  //  val temp = (
  //    someAddr(
  //      someAddr.high
  //      downto prefetchAddrIncrStartIdx
  //    )
  //  )

  //  (
  //    Cat(
  //      temp,
  //      U(s"${prefetchAddrIncrStartIdx}'d0")
  //    ),
  //    temp
  //  )
  //}
  def addrToBurstCnt(
    someAddr: UInt,
  ): UInt = {
    require(
      someAddr.getWidth >= log2Up(burstCntMaxNumBytes)
    )

    someAddr(
      log2Up(burstCntMaxNumBytes) - 1
      downto log2Up(dataWidth / 8)
    )
  }

  def burstAddr(
    someAddr: UInt,
    someBurstCnt: UInt,
    incrBurstCnt: Boolean,
  ) = {
    require(
      someBurstCnt.getWidth == burstCntWidth
    )
    if (incrBurstCnt) {
      someBurstCnt := someBurstCnt + 1
    }
    Cat(
      someAddr(
        someAddr.high
        downto someBurstCnt.getWidth + log2Up(dataWidth / 8)
      ),
      someBurstCnt,
      U(s"${log2Up(dataWidth / 8)}'d0"),
    ).asUInt
  }

  cacheCfg match {
    case Some(cacheCfg) => {
      cacheCfg.busMainCfg = mainCfg
      cacheCfg.doRequires()

      println(
        s"kind:"
        //+ s"${cacheCfg.kind}cache
        + (
          cacheCfg.kind match {
            case LcvCacheKind.I => {
              s"Icache"
            }
            case LcvCacheKind.D => {
              s"Dcache"
            }
            case _ => {
              s"${cacheCfg.kind}"
            }
          }
        )
        + s": \n"
        + s"  tagWidth:${cacheCfg.tagWidth}\n"
        + s"  tagRange:${cacheCfg.tagRange}\n"
        + s"  nonCachedRange:${cacheCfg.nonCachedRange}\n"
        + s"  fullSetWidth:${cacheCfg.fullSetWidth}\n"
        + s"  setRange:${cacheCfg.setRange}\n"
      )
    }
    case None => {
    }
  }

  //def burstSize: Option[Int] = (
  //  burstCntWidth match {
  //    case Some(burstCntWidth) => {
  //      Some(1 << burstCntWidth)
  //    }
  //    case None => {
  //      None
  //    }
  //  }
  //)
  def srcWidth = mainCfg.srcWidth
  //def d2hErrorWidth = mainCfg.d2hErrorWidth

  def byteEnWidth: Int = (dataWidth / 8).toInt
  def byteSizeWidth: Int = log2Up(log2Up(byteEnWidth) + 1)
  def addrLoWidth: Int = log2Up(byteEnWidth)

  //println(
  //  s"testificate: ${byteSizeWidth} "
  //  + s"${log2Up(log2Up(64 / 8) + 1)}"
  //)
  //  //2
  //  // this allows up to a 64-bit value in a single transaction since
  //  // this is the `log2` of the number of bytes

  def addrByteWidth: Int = (addrWidth / 8).toInt
  require(
    (byteEnWidth * 8) == dataWidth,
    (
      f"It is required that "
      + f"(byteEnWidth:${byteEnWidth}) * 8 == dataWidth:${dataWidth}"
    )
  )
  require(
    (addrByteWidth * 8) == addrWidth,
    (
      f"It is required that "
      + f"(addrByteWidth:${addrByteWidth}) * 8) == addrWidth:${addrWidth}"
    )
  )
  def needSameDataWidth(
    that: LcvBusConfig
  ): Unit = {
    require(
      this.dataWidth == that.dataWidth,
      s"It is required that "
      + s"dataWidth:${this.dataWidth} == that.dataWidth:${that.dataWidth}"
    )
  }
  def needSameAddrWidth(
    that: LcvBusConfig
  ): Unit = {
    require(
      this.addrWidth == that.addrWidth,
      s"It is required that "
      + s"addrWidth:${this.addrWidth} == that.addrWidth:${that.addrWidth}"
    )
  }
  def needSameBurstCntWidth(
    that: LcvBusConfig
  ): Unit = {
    require(
      this.burstCntWidth == that.burstCntWidth,
      s"It is required that "
      + s"burstCntWidth:${this.burstCntWidth} "
      + s"== that.burstCntWidth:${that.burstCntWidth}"
    )
  }
  //def needSameBurstSizeWidth(
  //  that: LcvBusConfig
  //): Unit = {
  //  require(
  //    this.burstSizeWidth == that.burstSizeWidth,
  //    s"It is required that "
  //    + s"burstSizeWidth:${this.burstSizeWidth} "
  //    + s"== that.burstSizeWidth:${that.burstSizeWidth}"
  //  )
  //}
  def needSameSrcWidth(
    that: LcvBusConfig
  ): Unit = {
    require(
      this.srcWidth == that.srcWidth,
      s"It is required that "
      + s"srcWidth:${this.srcWidth} == that.srcWidth:${that.srcWidth}"
    )
  }
}

case class LcvBusMemMapConfig(
  busCfg: LcvBusConfig,
  addrSliceHi: Int,
  addrSliceLo: Int,
  //optNumDevs: Option[Int]=None,
  optSliceSize: Option[Int]=None,
  optAddrSliceVal: Option[Int]=None,
) {
  //def addrSliceEnd = addrSliceStart + addrSliceWidth - 1
  def addrSliceWidth = addrSliceHi - addrSliceLo + 1
  def addrSliceSize = (
    optSliceSize match {
      case Some(mySliceSize) => {
        require(
          mySliceSize > 0
        )
        require(
          mySliceSize <= (1 << addrSliceWidth)
        )
        mySliceSize
      }
      case None => {
        (1 << addrSliceWidth)
      }
    }
  )


  def addrSliceRange = addrSliceHi downto addrSliceLo

  def addrSliceValUInt = {
    require(optAddrSliceVal != None)
    U(s"${addrSliceWidth}'d${optAddrSliceVal.get}")
  }

  require(
    addrSliceWidth > 0,
    s"need addrSliceWidth:${addrSliceWidth} > 0"
  )
  require(
    addrSliceWidth <= busCfg.addrWidth,
    s"need addrSliceWidth:${addrSliceWidth} "
    + s"<= busCfg.addrWidth:${busCfg.addrWidth}"
  )
  require(
    addrSliceLo >= 0,
    s"need addrSliceStart:${addrSliceLo} >= 0"
  )
  require(
    addrSliceLo < busCfg.addrWidth,
    s"need addrSliceStart:${addrSliceLo} "
    + s"< busCfg.addrWidth:${busCfg.addrWidth}"
  )
  require(
    addrSliceHi >= 0,
    s"need addrSliceEnd:${addrSliceHi} >= 0"
  )
  require(
    addrSliceHi < busCfg.addrWidth,
    s"need addrSliceEnd:${addrSliceHi} "
    + s"< busCfg.addrWidth:${busCfg.addrWidth}"
  )
}

//case class LcvBusCacheSeqlock(
//  cfg: LcvBusConfig,
//) extends Bundle {
//  require(
//    cfg.cacheCfg != None
//  )
//  require(
//    cfg.cacheCfg.get.coherent
//  )
//
//  val data = UInt(cfg.cacheCfg.get.seqlockWidth bits)
//
//  def isLocked(): Bool = data.lsb
//
//  def lock(
//    prev: UInt=data
//  ): Unit = {
//    // if not passing in `prev` at the call site,
//    // make sure to `setAsReg()`, etc.
//    data := prev | 0x1
//  }
//  def unlock(
//    prev: UInt=data
//  ): Unit = {
//    // if not passing in `prev` at the call site,
//    // make sure to `setAsReg()`, etc.
//    data := prev + 1
//  }
//}

//object LcvBusH2dCacheMsg //LcvBusH2dDataCacheMsg
//extends SpinalEnum(defaultEncoding=binarySequential) {
//  // this is from L1 to shared L2 
//  val
//    //--------
//    CMP_SEQLOCK,
//    //--------
//    // When you read a cache line from a lower tier cache, you check if
//    // your seqlock is the same as the next upper tier.
//    // If not, you fetch from the higher tier, provided it's not locked.
//    // FL4SHK NOTE: If it's locked, I'll just wait until it's unlocked
//    // (i.e. the other core finished its write)
//    //READ_CHECK_SEQLOCK,
//    START_READ_LINE,
//    FINISH_READ_LINE,
//    //--------
//    // Any access is guarded by the low-order bit of the seqlock.
//    // When it's 1, the lock is locked.
//    // When a write begins, you set this bit.
//    // When a write completes, you increment it (clearing the lock bit and
//    // updating the sequence number/marking the cache line as dirty).
//    //WRITE_CHECK_SEQLOCK,
//    START_WRITE_LINE,    // seqlock.lock()
//    FINISH_WRITE_LINE,   // seqlock.unlock()
//    //--------
//    // For an RMW, you either fail or retry if the sequence number from the
//    // read differs from the sequence number when you go to lock it.
//    ATOMIC_LL,
//    ATOMIC_SC
//    //--------
//    = newElement();
//}

//object LcvBusD2hCacheMsg
//extends SpinalEnum(defaultEncoding=binarySequential) {
//  val
//    A
//    = newElement();
//}

//object LcvBusH2dInstrCacheMsg
//extends SpinalEnum(defaultEncoding=binarySequential) {
//  val
//    READ_CHECK_SEQLOCK,
//    START_READ_LINE,
//    FINISH_READ_LINE
//    = newElement();
//}

case class LcvBusH2dPayloadMainNonBurstInfoShared(
  cfg: LcvBusConfig
) extends Bundle {
  val addr = UInt(cfg.addrWidth bits)
  val data = UInt(cfg.dataWidth bits)
  val isWrite = Bool()
  val src = UInt(cfg.srcWidth bits)
}
case class LcvBusH2dPayloadMainNonBurstInfoByteEn(
  cfg: LcvBusConfig
) extends Bundle {
  val byteEn = UInt(cfg.byteEnWidth bits)
}
case class LcvBusH2dPayloadMainNonBurstInfoByteSizeEtc(
  cfg: LcvBusConfig
) extends Bundle {
  // `byteSize` should be fed into this formula
  // to calculate the actual number of bytes of the operation:
  // `1 << byteSize`,
  //
  // To get the number of bits of the operation, use this formula:
  // `(1 << byteSize) * 8`
  //
  // >>> [(x, (1 << x), ((1 << x) * 8)) for x in range(5)]
  // [(0, 1, 8), (1, 2, 16), (2, 4, 32), (3, 8, 64), (4, 16, 128)]
  val byteSize = UInt(cfg.byteSizeWidth bits)
  //val haveFullWord = Bool()
}
case class LcvBusH2dPayloadMainNonBurstInfo(
  cfg: LcvBusConfig
) extends Bundle {
  val infoShared = LcvBusH2dPayloadMainNonBurstInfoShared(cfg=cfg)
  def addr = infoShared.addr
  def data = infoShared.data
  def isWrite = infoShared.isWrite
  def src = infoShared.src

  val infoByteEn = (cfg.haveByteEn) generate (
    LcvBusH2dPayloadMainNonBurstInfoByteEn(cfg=cfg)
  )
  def byteEn = infoByteEn.byteEn

  val infoByteSizeEtc = (
    !cfg.haveByteEn
    || cfg.keepByteSize
  ) generate (
    LcvBusH2dPayloadMainNonBurstInfoByteSizeEtc(cfg=cfg)
  )
  def byteSize = infoByteSizeEtc.byteSize
  //def haveFullWord = infoByteSizeEtc.haveFullWord
  //val byteEn = (cfg.haveByteEn) generate (UInt(cfg.byteEnWidth bits))
  ////val byteShift = (!cfg.haveByteEn) generate (UInt(cfg.byteEnWidth bits))
  ////val byteMask = (!cfg.haveByteEn) generate (UInt(cfg.byteEnWidth bits))
  ////val haveFullWord = (!cfg.haveByteEn) generate (Bool())
  //val byteSize = (!cfg.haveByteEn) generate (UInt(cfg.byteSizeWidth bits))
  //val haveFullWord = (!cfg.haveByteEn) generate (Bool())
}

case class LcvBusH2dPayloadMainBurstInfo(
  cfg: LcvBusConfig,
) extends Bundle {
  val burstCnt = UInt(cfg.burstCntWidth bits)
  val burstFirst = Bool()
  val burstLast = Bool()
}

//case class LcvBusH2dPayloadCacheInfo(
//  cfg: LcvBusConfig,
//) extends Bundle {
//  val seqlock = LcvBusCacheSeqlock(cfg=cfg)
//  //val cacheFirst = Bool()       // starting cache-related operations
//  val cacheLast = Bool()        // ending cache-related operations
//  val lineValid = Bool()
//  val lineDirty = Bool()
//  //val msg = LcvBusH2dCacheMsg()
//}

case class LcvBusH2dPayload(
  cfg: LcvBusConfig,
) extends Bundle {
  //--------
  val mainNonBurstInfo = LcvBusH2dPayloadMainNonBurstInfo(cfg=cfg)
  def addr = mainNonBurstInfo.addr
  def data = mainNonBurstInfo.data
  def isWrite = mainNonBurstInfo.isWrite
  def src = mainNonBurstInfo.src
  def byteEn = mainNonBurstInfo.byteEn
  def byteSize = mainNonBurstInfo.byteSize
  //def haveFullWord = mainNonBurstInfo.haveFullWord
  //--------
  val mainBurstInfo = (
    //cfg.allowBurst
    cfg.burstKind != LcvBusBurstKind.NoBurst
  ) generate (
    LcvBusH2dPayloadMainBurstInfo(cfg=cfg)
  )
  //def burstSize = mainBurstInfo.burstSize
  def burstCnt = mainBurstInfo.burstCnt
  def burstFirst = mainBurstInfo.burstFirst
  def burstLast = mainBurstInfo.burstLast
  //--------
  //def atLastBurstAddr(
  //  someBurstCnt: UInt
  //)
  //def prefetchAddr(
  //) = {
  //  cfg.prefetchAddr(
  //    someAddr=addr,
  //  )
  //}
  def addrToBurstCnt() = {
    cfg.addrToBurstCnt(
      someAddr=addr
    )
  }
  def burstAddr(
    someBurstCnt: UInt,
    incrBurstCnt: Boolean,
  ) = {
    cfg.burstAddr(
      someAddr=addr,
      someBurstCnt=someBurstCnt,
      incrBurstCnt=incrBurstCnt,
    )
    //require(
    //  someBurstCnt.getWidth == cfg.burstCntWidth
    //)
    //Cat(
    //  addr(
    //    addr.high
    //    downto someBurstCnt.getWidth + log2Up(cfg.dataWidth / 8)
    //  ),
    //  someBurstCnt,
    //  U(s"${log2Up(cfg.dataWidth / 8)}'d0"),
    //).asUInt
  }
  //def selfBurstAddr() = this.burstAddr(someBurstCnt=burstCnt)
  //--------
  //val cacheInfo = (
  //  cfg.cacheCfg != None
  //  && cfg.cacheCfg.get.coherent
  //) generate (
  //  LcvBusH2dPayloadCacheInfo(cfg=cfg)
  //)
  //def cacheSeqlock = cacheInfo.seqlock
  ////def cacheFirst = cacheInfo.cacheFirst
  //def cacheLast = cacheInfo.cacheLast
  //def cacheLineValid = cacheInfo.lineValid
  //def cacheLineDirty = cacheInfo.lineDirty
  ////def cacheMsg = cacheInfo.msg
  //--------
  val txnCnt = (cfg.optTxnCntWidth != None) generate (
    UInt(cfg.optTxnCntWidth.get bits)
  )
  //--------
}

case class LcvBusD2hPayloadMainNonBurstInfoShared(
  cfg: LcvBusConfig,
) extends Bundle {
  val data = UInt(cfg.dataWidth bits)
  val src = UInt(cfg.srcWidth bits)
  //val error = UInt(cfg.d2hErrorWidth bits)
}
case class LcvBusD2hPayloadMainNonBurstInfoByteSizeEtc(
  cfg: LcvBusConfig,
) extends Bundle {
  // `byteSize` should be fed into this formula
  // to calculate the actual number of bytes of the operation:
  // `1 << byteSize`,
  //
  // To get the number of bits of the operation, use this formula:
  // `(1 << byteSize) * 8`
  //
  // >>> [(x, (1 << x), ((1 << x) * 8)) for x in range(5)]
  // [(0, 1, 8), (1, 2, 16), (2, 4, 32), (3, 8, 64), (4, 16, 128)]
  val byteSize = UInt(cfg.byteSizeWidth bits)

  // the low `cfg.byteSizeWidth` bits of the address being accessed.
  val addrLo = UInt(
    //cfg.byteSizeWidth bits
    cfg.addrLoWidth bits
  )

  //val haveFullWord = Bool()
}
case class LcvBusD2hPayloadMainNonBurstInfo(
  cfg: LcvBusConfig,
  includeByteSizeEtc: Boolean,
) extends Bundle {
  //--------
  val infoShared = LcvBusD2hPayloadMainNonBurstInfoShared(cfg=cfg)
  def data = infoShared.data
  def src = infoShared.src
  //--------
  val infoByteSizeEtc = (includeByteSizeEtc) generate (
    LcvBusD2hPayloadMainNonBurstInfoByteSizeEtc(cfg=cfg)
  )
  def byteSize = infoByteSizeEtc.byteSize
  def addrLo = infoByteSizeEtc.addrLo
  ////def haveFullWord = infoByteSizeEtc.haveFullWord
  //--------
}

case class LcvBusD2hPayloadMainBurstInfo(
  cfg: LcvBusConfig,
) extends Bundle {
  val burstCnt = UInt(cfg.burstCntWidth bits)
  val burstFirst = Bool()
  val burstLast = Bool()
}

//case class LcvBusD2hPayloadCacheInfo(
//  cfg: LcvBusConfig,
//) extends Bundle {
//  val seqlock = LcvBusCacheSeqlock(cfg=cfg)
//  //val cacheFirst = Bool()       // starting cache-related operations
//  val cacheLast = Bool()        // ending cache-related operations
//  val lineValid = Bool()
//  val lineDirty = Bool()
//  //val msg = LcvBusH2dCacheMsg()
//}

case class LcvBusD2hPayload(
  cfg: LcvBusConfig,
  includeByteSizeEtc: Boolean=false,
) extends Bundle {
  //--------
  val mainNonBurstInfo = LcvBusD2hPayloadMainNonBurstInfo(
    cfg=cfg,
    includeByteSizeEtc=includeByteSizeEtc,
  )
  def data = mainNonBurstInfo.data
  def src = mainNonBurstInfo.src
  def byteSize = mainNonBurstInfo.byteSize
  def addrLo = mainNonBurstInfo.addrLo
  //--------
  val mainBurstInfo = (
    //cfg.allowBurst
    cfg.burstKind != LcvBusBurstKind.NoBurst
  ) generate (
    LcvBusD2hPayloadMainBurstInfo(cfg=cfg)
  )
  def burstCnt = mainBurstInfo.burstCnt
  def burstFirst = mainBurstInfo.burstFirst
  def burstLast = mainBurstInfo.burstLast
  //--------
  //val cacheInfo = (
  //  cfg.cacheCfg != None
  //  && cfg.cacheCfg.get.coherent
  //) generate (
  //  LcvBusD2hPayloadCacheInfo(cfg=cfg)
  //)
  //def cacheSeqlock = cacheInfo.seqlock
  ////def cacheFirst = cacheInfo.cacheFirst
  //def cacheLast = cacheInfo.cacheLast
  //def cacheLineValid = cacheInfo.lineValid
  //def cacheLineDirty = cacheInfo.lineDirty
  ////def cacheMsg = cacheInfo.msg
  //--------
  val txnCnt = (cfg.optTxnCntWidth != None) generate (
    UInt(cfg.optTxnCntWidth.get bits)
  )
  //--------
}

case class LcvBusIo(
  cfg: LcvBusConfig,
) extends Bundle with IMasterSlave {
  val h2dBus = (
    slave(Stream(LcvBusH2dPayload(cfg=cfg)))
  )
  val d2hBus = (
    master(Stream(LcvBusD2hPayload(cfg=cfg)))
  )

  def asMaster(): Unit = {
    master(h2dBus)
    slave(d2hBus)
    //if (cfg.cacheCfg != None) {
    //  
    //}
  }

  def <<(
    that: LcvBusIo,
  ): Unit = {
    this.h2dBus << that.h2dBus
    that.d2hBus << this.d2hBus
  }
  def >>(
    that: LcvBusIo,
  ): Unit = {
    that << this
  }
  def <-<(
    that: LcvBusIo,
  ): Unit = {
    this.h2dBus <-< that.h2dBus
    that.d2hBus <-< this.d2hBus
  }
  def >->(
    that: LcvBusIo,
  ): Unit = {
    that <-< this
  }
  def <-/<(
    that: LcvBusIo,
  ): Unit = {
    this.h2dBus <-/< that.h2dBus
    that.d2hBus <-/< this.d2hBus
  }
  def >/->(
    that: LcvBusIo,
  ): Unit = {
    that <-/< this
  }
}
