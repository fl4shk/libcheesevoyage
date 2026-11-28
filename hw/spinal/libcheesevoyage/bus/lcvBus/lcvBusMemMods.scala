package libcheesevoyage.bus.lcvBus

import scala.collection.immutable
import scala.collection.mutable._
import spinal.core._
import spinal.core.formal._
import spinal.core.sim._
import spinal.lib._
import spinal.lib.misc.pipeline._


import libcheesevoyage.general.WrPulseRdPipeRam
import libcheesevoyage.general.PipeSimpleDualPortMemDrivePayload
import libcheesevoyage.general.RamSdpPipeConfig
import libcheesevoyage.general.RamSdpPipeIo
import libcheesevoyage.general.RamSdpPipe

// A bus-attached BRAM, LUTRAM, etc.
case class LcvBusMemConfig(
  busCfg: LcvBusConfig,
  //mmapCfg: LcvBusMemMapConfig,
  depth: Int,
  init: Option[Seq[Bits]]=None,
  initBigInt: Option[Seq[BigInt]]=None,
  arrRamStyleAltera: String="no_rw_check, M10K",
  arrRamStyleXilinx: String="block",
  arrRwAddrCollisionXilinx: String="",
  busD2hFifoLatency: Int=2,
  optHaveExtraRamRdPort: Boolean=false,
  //optHaveExtraRamRdPipePorts: Boolean=false,
) {
  if (
    optHaveExtraRamRdPort
    //|| optHaveExtraRamRdPipePorts
  ) {
    require(
      depth <= 256,
      s"a depth greater than 256 was deemed too big for "
      + s"`optHaveExtraRamRdPort`!"
    )
  }

  val myBusCfg = LcvBusConfig(
    mainCfg=busCfg.mainCfg.mkCopyWithoutAllowingBurst(),
    cacheCfg=busCfg.cacheCfg,
  )
  val myFifoThingBusCfg = LcvBusConfig(
    mainCfg=myBusCfg.mainCfg.mkCopyWithTxnCnt(
      LcvBusDoStallFifoThing.myCntWidth
    ),
    cacheCfg=myBusCfg.cacheCfg,
  )
  val ramCfg = RamSdpPipeConfig(
    wordType=Bits(myBusCfg.dataWidth bits),
    depth=depth,
    optIncludeWrByteEn=true,
    init=init,
    initBigInt=initBigInt,
    arrRamStyleAltera=arrRamStyleAltera,
    arrRamStyleXilinx=arrRamStyleXilinx,
    arrRwAddrCollisionXilinx=arrRwAddrCollisionXilinx,
  )
  //def busCfg = mmapCfg.busCfg

  //def depth = mmapCfg.addrSliceSize

  def myRamAddrRshift = log2Up(myFifoThingBusCfg.dataWidth / 8)
}

case class LcvBusMemIo(
  cfg: LcvBusMemConfig,
  private[libcheesevoyage] useMyBusCfg: Boolean=false
) extends Bundle {
  val bus = slave(
    LcvBusIo(cfg=(
      if (!useMyBusCfg) (
        cfg.busCfg
      ) else (
        cfg.myBusCfg
      )
    ))
  )

  val extraRamRdEn = (
    cfg.optHaveExtraRamRdPort
  ) generate (
    in(Bool())
  )
  val extraRamRdAddr = (
    cfg.optHaveExtraRamRdPort
  ) generate (
    in(UInt(log2Up(cfg.depth) bits))
  )
  val extraRamRdData = (
    cfg.optHaveExtraRamRdPort
  ) generate (
    // NOTE:
    // it looks like we don't *have* to use `cfg.myBusCfg`,
    // because as of this writing,
    // `cfg.busCfg.dataWidth`
    // *should* be the same as
    // `cfg.myBusCfg.dataWidth`
    out(UInt(cfg.busCfg.dataWidth bits))
  )

  //val rdAddrPipe = (
  //  cfg.optHaveExtraRamRdPipePorts
  //) generate (
  //  slave(Stream(
  //    PipeSimpleDualPortMemDrivePayload(
  //      dataType=UInt(cfg.busCfg.dataWidth bits),
  //      wordCount=cfg.depth,
  //    )
  //  ))
  //)
  //val rdDataPipe = (
  //  cfg.optHaveExtraRamRdPipePorts
  //) generate (
  //  master(Stream(
  //    UInt(cfg.busCfg.dataWidth bits)
  //  ))
  //)
}

private[libcheesevoyage] case class LcvBusMemImpl(
  cfg: LcvBusMemConfig,
) extends Component {
  //--------
  //def busCfg = cfg.busCfg
  def myBusCfg = cfg.myBusCfg

  def myFifoThingBusCfg = cfg.myFifoThingBusCfg
  //--------
  val io = LcvBusMemIo(cfg=cfg)
  //--------
  val ram = RamSdpPipe(cfg=cfg.ramCfg)
  val nonBusDuplRam = (
    cfg.optHaveExtraRamRdPort
  ) generate (
    RamSdpPipe(cfg=cfg.ramCfg)
  )
  if (cfg.optHaveExtraRamRdPort) {
    nonBusDuplRam.io.wrEn := ram.io.wrEn
    nonBusDuplRam.io.wrAddr := ram.io.wrAddr
    if (ram.io.wrByteEn != null) {
      nonBusDuplRam.io.wrByteEn := ram.io.wrByteEn
    }
    nonBusDuplRam.io.wrData := ram.io.wrData
    nonBusDuplRam.io.rdEn := io.extraRamRdEn
    nonBusDuplRam.io.rdAddr := io.extraRamRdAddr
    io.extraRamRdData := nonBusDuplRam.io.rdData.asUInt
  }

  val rdLineWord = cloneOf(ram.io.rdData.asUInt)
  rdLineWord := ram.io.rdData.asUInt

  ram.io.wrEn := False
  //--------
  object State extends SpinalEnum(
    defaultEncoding=(
      //binarySequential
      binaryOneHot
    )
  ) {
    val
      INIT,
      IDLE,
      LOAD_HIT_DO_STALL_PIPE_3,
      LOAD_HIT_DO_STALL_PIPE_2,
      LOAD_HIT_DO_STALL_PIPE_1,
      LOAD_HIT_DO_STALL,
      LOAD_HIT_DO_STALL_POST,
      STORE_HIT_DO_STALL_PIPE_1,
      STORE_HIT_DO_STALL,

      WAIT_D2H_FIFO_EMPTY

      = newElement();
  }

  val rState = (
    Reg(State())
    init(State.INIT)
  )
  //--------
  val myH2dPopBusCfg = (
    LcvBusDoStallFifoThing.mkFifoPopCfg(busCfg=myFifoThingBusCfg)
  )
  val myH2dReptThing = LcvBusDoStallH2dReptThing(
    busCfg=myH2dPopBusCfg
  )

  //val myH2dDoStallFifoThing = LcvBusDoStallFifoThing(
  //  busCfg=myFifoThingBusCfg,
  //  includeDoInit=false,
  //)
  //io.bus.h2dBus.translateInto(
  //  //myH2dDoStallFifoThing.io.push
  //  myH2dReptThing.io.push
  //)(
  //  dataAssignment=(outp, inp) => {
  //    //outp.busPayload := inp
  //    outp.mainNonBurstInfo := inp.mainNonBurstInfo
  //    outp.txnCnt.allowOverride
  //    outp.txnCnt := (
  //      (
  //        RegNextWhen(
  //          (outp.txnCnt.asSInt + 1),
  //          cond=myH2dReptThing.io.push.fire,
  //        )
  //        init(-2)
  //      ).asUInt
  //    )
  //  }
  //)
  val myFifoThingDoStall = Bool()
  myFifoThingDoStall := (
    RegNext(myFifoThingDoStall, init=myFifoThingDoStall.getZero)
  )
  myH2dReptThing.io.doStall := myFifoThingDoStall
  //val rSeenMyFifoThingDoStallCnt = (
  //  Reg(UInt(log2Up(LcvBusDoStallFifoThing.fifoDepthMain + 1) + 1 bits))
  //  init(0x0)
  //)
  //myH2dDoStallFifoThing.io.doStall := myFifoThingDoStall

  val myH2dToWrByteEnStmAdapter = (
    !myBusCfg.haveByteEn
  ) generate (LcvBusH2dShiftedDataEtcStreamAdapter(
    cfg=LcvBusH2dShiftedDataEtcStreamAdapterConfig(
      loBusCfg=myFifoThingBusCfg,
    )
  ))

  val myMainH2dPopStm = (
    Stream(LcvBusH2dPayload(
      cfg=myH2dPopBusCfg
    ))
  )

  val mySelH2dPopStm = (
    //cloneOf(myH2dDoStallFifoThing.io.pop)
    //cloneOf(io.bus.h2dBus)
    //Stream(LcvBusH2dPayload(
    //  cfg=myH2dPopBusCfg
    //))
    //cloneOf(myMainH2dPopStm)
    cloneOf(myH2dReptThing.io.pop)
  )
  mySelH2dPopStm << myH2dReptThing.io.pop
  //val mySelH2dPop
  def mySelH2dPopPayload = mySelH2dPopStm.payload//.busPayload

  io.bus.h2dBus.translateInto(
    if (!myBusCfg.haveByteEn) (
      myH2dToWrByteEnStmAdapter.io.loH2dBus
    ) else (
      myMainH2dPopStm
    )
  )(
    dataAssignment=(outp, inp) => {
      //outp := inp
      outp.mainNonBurstInfo := inp.mainNonBurstInfo
      outp.txnCnt.allowOverride
      outp.txnCnt := (
        (
          RegNextWhen(
            (outp.txnCnt.asSInt + 1),
            cond=io.bus.h2dBus.fire,
          )
          init(-2)
        ).asUInt
      )
    }
  )

  if (!myBusCfg.haveByteEn) {
    myH2dToWrByteEnStmAdapter.io.hiH2dBus.translateInto(
      myMainH2dPopStm
    )(
      dataAssignment=(outp, inp) => {
        outp := inp
        outp.txnCnt.allowOverride
        outp.txnCnt := myH2dToWrByteEnStmAdapter.io.loH2dBus.txnCnt
      }
    )
  }

  //myMainH2dPopStm.ready := !myFifoThingDoStall
  //myH2dReptThing.io.push << myMainH2dPopStm
  myMainH2dPopStm.translateInto(
    myH2dReptThing.io.push
  )(
    dataAssignment=(outp, inp) => {
      outp.busPayload := inp
    }
  )
  mySelH2dPopStm.ready := False

  //val myH2dPopThrowArea = new Area {
  //  val myH2dThrowCond = Bool()
  //  val myTempH2dPopStm = myH2dDoStallFifoThing.io.pop.throwWhen(
  //    myH2dThrowCond
  //  )
  //  myH2dThrowCond := False
  //  //myH2dPopStm.ready := False
  //  myH2dPopStm << myTempH2dPopStm
  //}
  val rH2dPayload = (
    RegNextWhen(
      mySelH2dPopStm.payload,
      cond=mySelH2dPopStm.fire,
      init=mySelH2dPopStm.payload.getZero,
    )
  )
  def rBusAddr = rH2dPayload.addr
  val rDel2H2dPayload = (
    RegNext/*When*/(
      next=rH2dPayload,
      //cond=myH2dPopStm.fire,
      init=rH2dPayload.getZero,
    )
  )
  def rDel2BusAddr = rDel2H2dPayload.addr

  val rSavedH2dPayload = (
    Reg(cloneOf(rH2dPayload))
    init(rH2dPayload.getZero)
  )
  def rSavedBusAddr = rSavedH2dPayload.addr

  val myD2hShiftedDataStmAdapter = (
    !myBusCfg.haveByteEn
  ) generate (
    LcvBusD2hShiftedDataEtcStreamAdapter(
      cfg=LcvBusD2hShiftedDataEtcStreamAdapterConfig(
        busCfg=myBusCfg
      )
    )
  )
  val myD2hPushStm = Stream(
    LcvBusDoStallFifoThingPayload(
      LcvBusD2hPayload(
        cfg=myFifoThingBusCfg,
        includeByteSizeEtc=(!myFifoThingBusCfg.haveByteEn),
      ),
    )
  )

  myD2hPushStm.valid := False
  //myH2dReptThing.io.finishTxn.valid := myD2hPushStm.fire
  //myH2dReptThing.io.finishTxn.payload := (
  //  myD2hPushStm.busPayload.txnCnt
  //)

  val myD2hFifo = StreamFifo(
    dataType=LcvBusD2hPayload(cfg=myBusCfg),
    depth=(myFifoThingBusCfg.maxBurstSizeMinus1 + 1),
    latency=cfg.busD2hFifoLatency,
    forFMax=true,
  )

  myD2hFifo.io.pop.translateInto(io.bus.d2hBus)(
    dataAssignment=(outp, inp) => {
      outp.mainNonBurstInfo := inp.mainNonBurstInfo
    }
  )
  //val myD2hAlmostDonePushStm = cloneOf(myD2hPushStm)
  //myD2hAlmostDonePushStm << myD2hPushStm
  //myD2hAlmostDonePushStm << myD2hPushStm.throwWhen(
  //  myD2hPushStm.busPayload.txnCnt.asSInt
  //  === (
  //    RegNextWhen(
  //      myD2hPushStm.busPayload.txnCnt.asSInt,
  //      cond=myD2hPushStm.fire,
  //    )
  //    init(1)
  //  )
  //)

  // NOTE: this was previously `myD2hAlmostDonePushStm.translateInto`
  myD2hPushStm.translateInto(
    if (cfg.myFifoThingBusCfg.haveByteEn) (
      myD2hFifo.io.push
    ) else (
      myD2hShiftedDataStmAdapter.io.loD2hBus
    )
  )(
    dataAssignment=(outp, inp) => {
      outp.mainNonBurstInfo := inp.busPayload.mainNonBurstInfo
    }
  )

  if (!cfg.myFifoThingBusCfg.haveByteEn) {
    myD2hFifo.io.push << myD2hShiftedDataStmAdapter.io.hiD2hBus
  }

  def doRamReadSync(
    busAddr: UInt,
    setEn: Int=0,
  ): Unit = {
    if (setEn == 1) {
      ram.io.rdEn := True
    } else if (setEn == 2) {
      ram.io.rdEn := (
        RegNext(
          next=(
            //mySelH2dPopStm.valid
            mySelH2dPopStm.fire
          ),
          init=False,
        )
        //&& !myFifoThingDoStall
      )
    } 
    ram.io.rdAddr := {
      //println(
      //  s"test info: busAddr("
      //  + s"${busAddr.high} downto ${myRamAddrRshift}"
      //  + s")"
      //)
      (
        (
          busAddr(busAddr.high downto cfg.myRamAddrRshift)
        )
        .resize(ram.io.rdAddr.getWidth)
      )
    }
  }
  def doRamWrite(
    busAddr: UInt,
    lineWord: UInt,
    byteEn: Option[UInt],
    setEn: Boolean=true,
  ): Unit = {
    if (setEn) {
      ram.io.wrEn := True
    }
    ram.io.wrAddr := (
      (busAddr(busAddr.high downto cfg.myRamAddrRshift))
      .resize(ram.io.wrAddr.getWidth)
    )
    ram.io.wrData := lineWord.asBits
    byteEn match {
      case Some(byteEn) => {
        ram.io.wrByteEn := byteEn.asBits
      }
      case None => {
        ram.io.wrByteEn := (
          B(ram.io.wrByteEn.getWidth bits, default -> True)
        )
      }
    }
  }

  doRamReadSync(
    busAddr=mySelH2dPopPayload.addr,
    setEn=2,
  )
  doRamWrite(
    busAddr=(
      RegNext(
        RegNext(
          mySelH2dPopPayload.addr,
          init=mySelH2dPopPayload.addr.getZero
        ),
        init=mySelH2dPopPayload.addr.getZero,
      )
    ),
    lineWord=(
      RegNext(
        RegNext(
          mySelH2dPopPayload.data,
          init=mySelH2dPopPayload.data.getZero
        ),
        init=mySelH2dPopPayload.data.getZero,
      )
    ),
    byteEn=Some(
      RegNext(
        RegNext(
          mySelH2dPopPayload.byteEn,
          init=mySelH2dPopPayload.byteEn.getZero
        ),
        init=mySelH2dPopPayload.byteEn.getZero,
      ),
    ),
    setEn=false,
  )
  //--------
  myD2hPushStm.payload := (
    RegNext(myD2hPushStm.payload, init=myD2hPushStm.payload.getZero)
  )

  def myD2hPayload = myD2hPushStm.busPayload
  //--------
  def doPopH2dFifo(): Unit = {
    mySelH2dPopStm.ready := True
  }

  //val myDoStallH2dThrowThing = (
  //  LcvBusDoStallH2dThrowThing(busCfg=cfg.myFifoThingBusCfg)
  //)
  //myDoStallH2dThrowThing.io.push.valid := (
  //  myH2dDoStallFifoThing.io.pop.valid
  //  //&& rState === State.IDLE
  //  && rState.asBits(1)
  //)
  //myDoStallH2dThrowThing.io.push.payload := (
  //  myH2dDoStallFifoThing.io.pop.busPayload.txnCnt
  //)

  //val myFullTempIgnoreDupCntCond = (
  //  myDoStallH2dThrowThing.io.myThrowCondMain
  //  //&& History[Bool](
  //  //  that=True,
  //  //  when=(
  //  //    myH2dPopStm.fire
  //  //    //myD2hPushStm.fire
  //  //    //myH2dDoStallFifoThing.io.pop.fire
  //  //    //&& !myH2dPopThrowArea.myH2dThrowCond
  //  //  ),
  //  //  length=(
  //  //    //2
  //  //    //4
  //  //    //3
  //  //    5
  //  //  ),
  //  //  init=False,
  //  //).last
  //)

  //def doIgnoreInvalidFifoThingPopCnt(
  //): Unit = {
  //  when (myFullTempIgnoreDupCntCond) {
  //    myH2dPopThrowArea.myH2dThrowCond := True
  //  }
  //}

  val rMyTempDoSaveCond = (
    Vec.fill(4)(
      RegNext(
        RegNext(
          (
            mySelH2dPopStm.fire
            //&& !myFullTempIgnoreDupCntCond
          ),
          init=False
        ),
        init=False
      )
    )
  )
  val rHadRamWritePastTwoCycles = Vec.fill(2)(
    RegNext(
      ram.io.wrEn
      || RegNext(ram.io.wrEn, init=False),
      init=False
    )
  )
  //val myTempUpdateSavedH2dPayloadCond = Bool()
  //myTempUpdateSavedH2dPayloadCond := True

  //--------
  switch (rState) {
    is (State.INIT) {
      rState := State.IDLE
    }
    is (State.IDLE) {
      myFifoThingDoStall := False
      myD2hPushStm.valid := False
      //doIgnoreInvalidFifoThingPopCnt()
      doPopH2dFifo()

      when (
        rMyTempDoSaveCond(0)
        //&& myTempUpdateSavedH2dPayloadCond
        //&& RegNext(
        //  RegNext(mySelH2dPopStm.fire, init=False),
        //  init=False
        //)
      ) {
        rSavedH2dPayload := (
          //rH2dPayload
          rDel2H2dPayload
        )
      }
      if (rSavedH2dPayload.mainNonBurstInfo.infoByteSizeEtc != null) {
        when (
          rMyTempDoSaveCond(1)
          //&& myTempUpdateSavedH2dPayloadCond
          //&& RegNext(
          //  RegNext(mySelH2dPopStm.fire, init=False),
          //  init=False
          //)
        ) {
          rSavedH2dPayload.byteSize := (
            //rH2dPayload.byteSize
            rDel2H2dPayload.byteSize
          )
        }
      }
      when (
        rMyTempDoSaveCond(2)
        //&& myTempUpdateSavedH2dPayloadCond
        //RegNext(
        //  RegNext(mySelH2dPopStm.fire, init=False),
        //  init=False
        //)
      ) {
        myD2hPushStm.busPayload.src := (
          rDel2H2dPayload.src
        )
        if (!cfg.myFifoThingBusCfg.haveByteEn) {
          myD2hPushStm.busPayload.byteSize := (
            rDel2H2dPayload.byteSize
          )
          myD2hPushStm.busPayload.addrLo := (
            rDel2H2dPayload.addr(
              cfg.myFifoThingBusCfg.addrLoWidth - 1 downto 0
            )
          )
        }
        myD2hPushStm.busPayload.txnCnt := (
          rDel2H2dPayload.txnCnt
        )
      }

      switch (
        rMyTempDoSaveCond(3)
        ////RegNext(
        ////  RegNext(mySelH2dPopStm.fire, init=False),
        ////  init=False
        ////)
        //## haveHit
        //## rdLineAttrs.dirty
        ## rDel2H2dPayload.isWrite
      ) {
        //is (
        //  M"100-"
        //  //M"10"
        //) {
        //  //// cache miss, and line isn't dirty
        //  // cache miss
        //  rState := State.RECV_LINE_FROM_HI_BUS_PIPE_1
        //  myFifoThingDoStall := True
        //  mySelH2dPopStm.ready := (
        //    //True
        //    False
        //  )
        //  //myTempUpdateSavedH2dPayloadCond := False
        //}

        //is (
        //  M"101-"
        //) {
        //  // cache miss, and line is dirty
        //  rState := State.SEND_LINE_TO_HI_BUS_PIPE_3
        //  myFifoThingDoStall := True
        //  mySelH2dPopStm.ready := (
        //    //True
        //    False
        //  )
        //  //myTempUpdateSavedH2dPayloadCond := False
        //}

        is (
          //M"100"
          //M"101"
          //M"11"
          //M"11-0"
          M"10"
        ) {
          // load
          //mySelH2dPopStm.ready := True
          myD2hPushStm.valid := True
          myD2hPushStm.busPayload.data := rdLineWord
          if (!cfg.myFifoThingBusCfg.haveByteEn) {
            myD2hPushStm.busPayload.byteSize := (
              rDel2H2dPayload.byteSize
            )
            myD2hPushStm.busPayload.addrLo := (
              rDel2H2dPayload.addr(
                cfg.myFifoThingBusCfg.addrLoWidth - 1 downto 0
              )
            )
          }

          when (rHadRamWritePastTwoCycles.head) {
            myD2hPushStm.valid := False
          }
          when (
            rHadRamWritePastTwoCycles.last
            || !myD2hPushStm.ready
          ) {
            mySelH2dPopStm.ready := False
            myFifoThingDoStall := True
            rState := State.LOAD_HIT_DO_STALL_PIPE_3
            //myTempUpdateSavedH2dPayloadCond := False

          } otherwise {
            //doPopH2dFifo()
          }
        }
        is (
          //M"101"
          //M"111"
          //M"11-1"
          M"11"
        ) {
          // store
          ram.io.wrEn := True

          //mySelH2dPopStm.ready := True
          myD2hPushStm.valid := True
          if (!cfg.myFifoThingBusCfg.haveByteEn) {
            myD2hPushStm.busPayload.byteSize := (
              rDel2H2dPayload.byteSize
            )
            myD2hPushStm.busPayload.addrLo := (
              rDel2H2dPayload.addr(
                cfg.myFifoThingBusCfg.addrLoWidth - 1 downto 0
              )
            )
          }

          when (!myD2hPushStm.ready) {
            mySelH2dPopStm.ready := False
            myFifoThingDoStall := True
            rState := State.STORE_HIT_DO_STALL_PIPE_1
            //myTempUpdateSavedH2dPayloadCond := False
          } otherwise {
            //doPopH2dFifo()
          }
        }
        default {
        }
      }
    }
    is (State.LOAD_HIT_DO_STALL_PIPE_3) {
      rState := State.LOAD_HIT_DO_STALL_PIPE_2
      ram.io.rdEn := False
      myD2hPushStm.valid := False
      mySelH2dPopStm.ready := False

      //myH2dReptThing.io.finishTxn.valid := True
      //myH2dReptThing.io.finishTxn.payload := (
      //  RegNext(
      //    rDel2H2dPayload.txnCnt,
      //    init=rDel2H2dPayload.txnCnt.getZero
      //  )
      //)
    }
    is (State.LOAD_HIT_DO_STALL_PIPE_2) {
      rState := State.LOAD_HIT_DO_STALL_PIPE_1
      myD2hPushStm.valid := False
      mySelH2dPopStm.ready := False
      ram.io.rdEn := False

      doRamReadSync(
        busAddr=rSavedH2dPayload.addr,
        setEn=0,
      )
    }
    is (State.LOAD_HIT_DO_STALL_PIPE_1) {
      rState := State.LOAD_HIT_DO_STALL
      ram.io.rdEn := True
      myD2hPushStm.valid := False
      mySelH2dPopStm.ready := False
    }
    is (State.LOAD_HIT_DO_STALL) {
      ram.io.rdEn := False

      mySelH2dPopStm.ready := False
      myD2hPushStm.busPayload.data := rdLineWord
      if (!cfg.myFifoThingBusCfg.haveByteEn) {
        myD2hPushStm.busPayload.byteSize := (
          rSavedH2dPayload.byteSize
        )
        myD2hPushStm.busPayload.addrLo := (
          rSavedH2dPayload.addr(
            cfg.myFifoThingBusCfg.addrLoWidth - 1 downto 0
          )
        )
      }
      myD2hPushStm.valid := True
      //myH2dReptThing.io.finishTxn.valid := False
      when (myD2hPushStm.fire) {
        //myFifoThingDoStall := False
        rState := State.LOAD_HIT_DO_STALL_POST
      }
    }
    is (State.LOAD_HIT_DO_STALL_POST) {
      ram.io.rdEn := False

      rState := State.WAIT_D2H_FIFO_EMPTY
    }
    is (State.STORE_HIT_DO_STALL_PIPE_1) {
      myD2hPushStm.valid := False
      ram.io.rdEn := False
      mySelH2dPopStm.ready := False

      //myH2dReptThing.io.finishTxn.valid := True
      //myH2dReptThing.io.finishTxn.payload := (
      //  RegNext(
      //    rDel2H2dPayload.txnCnt,
      //    init=rDel2H2dPayload.txnCnt.getZero
      //  )
      //)

      rState := State.STORE_HIT_DO_STALL
    }
    is (State.STORE_HIT_DO_STALL) {
      ram.io.rdEn := False

      mySelH2dPopStm.ready := False
      //myH2dReptThing.io.finishTxn.valid := False
      myD2hPushStm.valid := True
      when (myD2hPushStm.ready) {
        rState := State.WAIT_D2H_FIFO_EMPTY
      }
    }
    is (State.WAIT_D2H_FIFO_EMPTY) {
      ram.io.rdEn := False

      when (  
        !myD2hFifo.io.pop.valid
        //myD2hFifo.io.push.ready
      ) {
        //myFifoThingDoStall := False
        rState := State.IDLE
      }
    }
  }
}

case class LcvBusMem(
  cfg: LcvBusMemConfig
) extends Component {
  val io = LcvBusMemIo(cfg=cfg, useMyBusCfg=false)
  val myMemImpl = LcvBusMemImpl(cfg=cfg)
  if (cfg.optHaveExtraRamRdPort) {
    myMemImpl.io.extraRamRdEn := io.extraRamRdEn
    myMemImpl.io.extraRamRdAddr := io.extraRamRdAddr
    io.extraRamRdData := myMemImpl.io.extraRamRdData
  }
  val myDeburster = (
    //cfg.busCfg.allowBurst
    cfg.busCfg.burstKind != LcvBusBurstKind.NoBurst
  ) generate (LcvBusDeburster(cfg=LcvBusDebursterConfig(
    loBusCfg=cfg.busCfg
  )))
  if (
    //cfg.busCfg.allowBurst
    cfg.busCfg.burstKind != LcvBusBurstKind.NoBurst
  ) {
    io.bus <> myDeburster.io.loBus
    //myDeburster.io.hiBus <> myMemImpl.io.bus
    myDeburster.io.hiBus.h2dBus.translateInto(
      myMemImpl.io.bus.h2dBus
    )(
      dataAssignment=(
        outp, inp
      ) => {
        outp.mainNonBurstInfo := inp.mainNonBurstInfo
        //outp.mainBurstInfo := outp.mainBurstInfo.getZero
      }
    )
    myMemImpl.io.bus.d2hBus.translateInto(
      myDeburster.io.hiBus.d2hBus
    )(
      dataAssignment=(
        outp, inp
      ) => {
        outp.mainNonBurstInfo := inp.mainNonBurstInfo
      }
    )
  } else {
    io.bus <> myMemImpl.io.bus
  }
}

// `LcvBusMemSlowUnlessBurst` should probably be rewritten!
// This module doesn't play well with `libsnowhouse`'s `io.lcvIbus`
// *at least* (maybe it doesn't work well with `libsnowhouse`'s
// `io.lcvDbus` either?).
// Perhaps that is a design flaw in `libsnowhouse`, or perhaps it is a flaw
// with the implementation of `LcvBus`?
case class LcvBusMemSlowUnlessBurst(
  cfg: LcvBusMemConfig,
) extends Component {
  //--------
  def busCfg = cfg.busCfg
  require(
    //busCfg.allowBurst
    cfg.busCfg.burstKind == LcvBusBurstKind.Linear
  )
  //require(busCfg.haveByteEn)
  //--------
  val io = LcvBusMemIo(cfg=cfg)
  //--------
  val ram = RamSdpPipe(
    cfg=cfg.ramCfg
  )
  //--------
  object State
  extends SpinalEnum(defaultEncoding=binaryOneHot) {
    val
      IDLE,
      NON_BURST_READ_PIPE_1,
      NON_BURST,
      READ_BURST_PIPE_2,
      READ_BURST_PIPE_1,
      READ_BURST,
      READ_BURST_POST_1,
      WRITE_BURST,
      WRITE_BURST_POST_1,
      WAIT_D2H_FIFO_EMPTY
      = newElement()
  }
  val rState = (
    Reg(State())
    init(State.IDLE)
  )
  //--------
  //val rH2dPayload = (
  //  RegNext(io.bus.h2dBus.payload, init=io.bus.h2dBus.payload.getZero)
  //)
  val myTempBusCfg = (
    if (!busCfg.haveByteEn) (
      LcvBusConfig(
        mainCfg=busCfg.mainCfg.mkCopyWithByteEn(Some(true)),
        cacheCfg=busCfg.cacheCfg,
      )
    ) else (
      busCfg
    )
  )
  val myH2dStm = (
    //cloneOf(io.bus.h2dBus)
    Stream(LcvBusH2dPayload(cfg=myTempBusCfg))
  )
  //def myH2dPayload = myH2dStm.payload
  val rSavedH2dPayload = (
    Reg(cloneOf(myH2dStm.payload))
    init(myH2dStm.payload.getZero)
  )
  //myH2dStm.ready.setAsReg() init(False)
  //io.bus.d2hBus.valid.setAsReg() init(False)
  //io.bus.d2hBus.payload.setAsReg() init(io.bus.d2hBus.payload.getZero)
  val rH2dReady = Reg(Bool(), init=False)
  val rD2hValid = Reg(Bool(), init=False)
  val rD2hPayload = {
    //Reg(cloneOf(io.bus.d2hBus.payload), init=io.bus.d2hBus.payload.getZero)
    val temp = Reg(
      LcvBusD2hPayload(
        cfg=busCfg,
        includeByteSizeEtc=(!busCfg.haveByteEn)
      )
    )
    temp.init(temp.getZero)
    temp
  }
  myH2dStm.ready := rH2dReady
  //io.bus.d2hBus.valid := rD2hValid
  //io.bus.d2hBus.payload := rD2hPayload
  val myH2dShiftedDataStmAdapter = (
    !busCfg.haveByteEn
  ) generate (
    LcvBusH2dShiftedDataEtcStreamAdapter(
      cfg=LcvBusH2dShiftedDataEtcStreamAdapterConfig(
        loBusCfg=busCfg
      )
    )
  )
  val myD2hShiftedDataStmAdapter = (
    !busCfg.haveByteEn
  ) generate (
    LcvBusD2hShiftedDataEtcStreamAdapter(
      cfg=LcvBusD2hShiftedDataEtcStreamAdapterConfig(
        busCfg=busCfg
      )
    )
  )

  val myD2hFifo = (
    StreamFifo(
      dataType=(
        //UInt(busCfg.dataWidth bits)
        cloneOf(io.bus.d2hBus.payload)
      ),
      depth=(busCfg.maxBurstSizeMinus1 + 1),
      latency=cfg.busD2hFifoLatency,
      forFMax=true,
    )
  )
  io.bus.d2hBus << myD2hFifo.io.pop
  val myD2hStm = (
    //cloneOf(myD2hFifo.io.push)
    Stream(
      LcvBusD2hPayload(
        cfg=busCfg,
        includeByteSizeEtc=(!busCfg.haveByteEn)
      )
    )
  )

  myD2hStm.valid := rD2hValid
  myD2hStm.payload := rD2hPayload
  if (!busCfg.haveByteEn) {
    //myH2dShiftedDataStmAdapter
    myH2dShiftedDataStmAdapter.io.loH2dBus << io.bus.h2dBus
    myH2dStm << myH2dShiftedDataStmAdapter.io.hiH2dBus

    //myD2hShiftedDataStmAdapter.io.addr := rSavedH2dPayload.addr
    //myD2hShiftedDataStmAdapter.io.byteSize := rSavedH2dPayload.byteSize
    myD2hShiftedDataStmAdapter.io.loD2hBus << myD2hStm
    myD2hFifo.io.push << myD2hShiftedDataStmAdapter.io.hiD2hBus
  } else {
    myH2dStm << io.bus.h2dBus
    myD2hFifo.io.push.valid := rD2hValid
    myD2hFifo.io.push.payload := rD2hPayload
  }

  def myRamAddrRshift = log2Up(busCfg.dataWidth / 8)
  def myRamAddrRange = (
    ram.io.rdAddr.high + myRamAddrRshift downto myRamAddrRshift
  )

  //val rRamRdEn = Reg(Bool(), init=True)
  //ram.io.rdEn := rRamRdEn

  ram.io.rdEn := False
  ram.io.rdAddr := myH2dStm.addr(myRamAddrRange)

  ram.io.wrEn := False
  ram.io.wrAddr := myH2dStm.addr(myRamAddrRange)
  ram.io.wrData := myH2dStm.data.asBits
  ram.io.wrByteEn := myH2dStm.byteEn.asBits
  //val rRamWrEn = Reg(Bool(), init=False)
  //val rRamWrAddr = (
  //  Reg(cloneOf(ram.io.wrAddr), init=ram.io.wrAddr.getZero)
  //)
  //val rRamWrData = (
  //  Reg(cloneOf(ram.io.wrData), init=ram.io.wrData.getZero)
  //)
  //val rRamWrByteEn = (
  //  Reg(cloneOf(ram.io.wrByteEn), init=ram.io.wrByteEn.getZero)
  //)
  //ram.io.wrEn := rRamWrEn
  //ram.io.wrAddr := rRamWrAddr
  //ram.io.wrData := rRamWrData
  //ram.io.wrByteEn := rRamWrByteEn

  //println(
  //  s"testificate: ${busCfg.burstCntWidth}"
  //)
  def myRdBurstCnt0InitVal = (
    // -2
    //U(rRdBurstCnt(1).getWidth bits, 0 -> False, default -> True)
    //U(busCfg.burstCntWidth bits, 0 -> False, default -> True)
    //(-S(s"${busCfg.burstCntWidth}'d2")).asUInt
    -2
  )
  val rRdBurstCnt = (
    Vec[SInt](List(
      (Reg(SInt(busCfg.burstCntWidth bits)) init(myRdBurstCnt0InitVal)),
      (Reg(SInt(busCfg.burstCntWidth bits)) init(0x0)),
    ))
  )
  def doInitRdBurstCnt(): Unit = {
    // `rRdBurstCnt(0)` is the lagging counter, used to determine when
    // we're done filling `myD2hFifo`
    // `rRdBurstCnt(0)` is lagging behind by two because it takes two
    // cycles to read a value from a `RamSdpPipe`, and this allows us to
    // pipeline said reads during a an `LcvBus` read burst.
    rRdBurstCnt(0) := myRdBurstCnt0InitVal
    // `rRdBurstCnt(1)` is the leading counter, used to determine when
    // we're done reading from `ram` during an `LcvBus` read burst.
    rRdBurstCnt(1) := 0x0
  }
  def doIncrRdBurstCnt(): Unit = {
    rRdBurstCnt.foreach(item => {
      item := item + 1
    })
  }

  val rWrBurstCnt = (
    Reg(UInt(busCfg.burstCntWidth bits))
    init(0x0)
  )
  rD2hPayload.src.allowOverride

  switch (rState) {
    is (State.IDLE) {
      rSavedH2dPayload := myH2dStm.payload

      rWrBurstCnt := 0x0

      rD2hValid := False
      rD2hPayload := rD2hPayload.getZero
      //when (myH2dStm.valid) {
      //  rD2hPayload.src := myH2dStm.src
      //}

      switch (
        myH2dStm.valid
        ## myH2dStm.isWrite
        ## myH2dStm.burstFirst
      ) {
        is (B"100") {
          // read, non-burst
          rState := State.NON_BURST_READ_PIPE_1
          //myH2dStm.ready := True
          //ram.io.rdEn := (
          //  //False
          //  //True
          //  False
          //)
          rH2dReady := (
            //True
            False
          )
        }
        is (B"101") {
          // read, burst
          rState := (
            State.READ_BURST_PIPE_2
            //State.READ_BURST_PIPE_1
          )
          //myH2dStm.ready := True
          ram.io.rdAddr := (
            myH2dStm.burstAddr(
              rRdBurstCnt(1).asUInt.getZero,
              incrBurstCnt=false,
            )(myRamAddrRange)
          )
          //rRdBurstCnt := 1
          doIncrRdBurstCnt()
          rH2dReady := True
          when (myH2dStm.valid) {
            rD2hPayload.src := myH2dStm.src
            if (!busCfg.haveByteEn) {
              rD2hPayload.byteSize := myH2dStm.byteSize
              rD2hPayload.addrLo := myH2dStm.burstAddr(
                rRdBurstCnt(1).asUInt.getZero,
                incrBurstCnt=false,
              )(busCfg.addrLoWidth - 1 downto 0)
            }
          }
          //rD2hPayload.burstFirst := False
        }
        is (B"110") {
          // write, non-burst
          rState := State.NON_BURST
          //myH2dStm.ready := True
          rH2dReady := True
          //when (myH2dStm.valid) {
          //  rD2hPayload.src := myH2dStm.src
          //}
          ram.io.rdEn := False
          ram.io.wrEn := True
        }
        is (B"111") {
          // write, burst
          rState := State.WRITE_BURST
          //myH2dStm.ready := False
          rH2dReady := False
          //when (myH2dStm.valid) {
          //  rD2hPayload.src := myH2dStm.src
          //}
        }
        default {
          // no active transaction
          //myH2dStm.ready := False
          rH2dReady := False
        }
      }
    }
    is (State.NON_BURST_READ_PIPE_1) {
      ram.io.rdEn := True
      rH2dReady := True
      rState := State.NON_BURST
    }
    is (State.NON_BURST) {
      //myH2dStm.ready := False
      //when (myH2dStm.fire) {
      //  rD2hPayload.src := myH2dStm.src
      //}
      ram.io.rdEn := False
      ram.io.wrEn := False
      when (myH2dStm.fire) {
        rD2hPayload.src := myH2dStm.src
        if (!busCfg.haveByteEn) {
          rD2hPayload.byteSize := myH2dStm.byteSize
          rD2hPayload.addrLo := myH2dStm.addr(
            busCfg.addrLoWidth - 1 downto 0
          )
        }
        rH2dReady := False
      }
      when (
        //!rH2dReady
        //||
        myH2dStm.fire
      ) {
        rD2hValid := True
        rD2hPayload.data.assignFromBits(ram.io.rdData)
      }
      when (myD2hFifo.io.push.fire) {
        rD2hValid := False
        rState := State.WAIT_D2H_FIFO_EMPTY
      }
    }
    is (State.READ_BURST_PIPE_2) {
      rState := State.READ_BURST_PIPE_1
      rH2dReady := False

      ram.io.rdEn := True
      ram.io.rdAddr := (
        rSavedH2dPayload.burstAddr(
          rRdBurstCnt(1).asUInt,
          incrBurstCnt=false
        )(myRamAddrRange)
      )
      //rRdBurstCnt.foreach(item => item := item + 1)

      doIncrRdBurstCnt()
    }
    is (State.READ_BURST_PIPE_1) {
      //myH2dStm.ready := False
      rState := State.READ_BURST
      ram.io.rdEn := True
      ram.io.rdAddr := (
        rSavedH2dPayload.burstAddr(
          rRdBurstCnt(1).asUInt,
          incrBurstCnt=false,
        )(myRamAddrRange)
      )
      //rRdBurstCnt := rRdBurstCnt + 1
      doIncrRdBurstCnt()

      rD2hValid := True
      rD2hPayload.burstFirst := True
      rD2hPayload.data := ram.io.rdData.asUInt
      if (!busCfg.haveByteEn) {
        rD2hPayload.byteSize := rSavedH2dPayload.byteSize
        rD2hPayload.addrLo := rSavedH2dPayload.burstAddr(
          rRdBurstCnt(1).asUInt,
          incrBurstCnt=false,
        )(busCfg.addrLoWidth - 1 downto 0)
      }
    }
    is (State.READ_BURST) {
      //myH2dStm.ready := False
      //rH2dReady := False
      ram.io.rdEn := RegNext(ram.io.rdEn, init=ram.io.rdEn.getZero)
      ram.io.rdAddr := (
        rSavedH2dPayload.burstAddr(
          rRdBurstCnt(1).asUInt,
          incrBurstCnt=false,
        )(myRamAddrRange)
      )
      //rD2hPayload.burstFirst := False
      //rRdBurstCnt := rRdBurstCnt + 1

      doIncrRdBurstCnt()
      rD2hPayload.data := ram.io.rdData.asUInt
      if (!busCfg.haveByteEn) {
        rD2hPayload.byteSize := rSavedH2dPayload.byteSize
        rD2hPayload.addrLo := rSavedH2dPayload.burstAddr(
          rRdBurstCnt(1).asUInt,
          incrBurstCnt=false,
        )(busCfg.addrLoWidth - 1 downto 0)
      }

      when (rD2hPayload.burstFirst) {
        rD2hPayload.burstFirst := False
      }
      //when (rRdBurstCnt === (1 << rRdBurstCnt.getWidth) - 2) {
      //  rD2hPayload.burstLast := True
      //}
      when (rRdBurstCnt(1) === 0x1) {
        ram.io.rdEn := False
      }
      when (
        rRdBurstCnt(1) === 0x1
        ////=== -1
        //=== U(rRdBurstCnt(0).getWidth bits, default -> True)
      ) {
        rD2hPayload.burstLast := True
      }
      when (rRdBurstCnt(1) === 0x2) {
        rD2hValid := False
        rD2hPayload.burstLast := False
        rState := State.WAIT_D2H_FIFO_EMPTY
      } otherwise {
      }
      //when (rD2hPayload.burstLast) {
      //  rD2hValid := False
      //  rD2hPayload.burstLast := False
      //  rState := State.WAIT_D2H_FIFO_EMPTY
      //}
    }
    //is (State.READ_BURST_POST_1) {
    //  
    //}
    is (State.WRITE_BURST) {
      when (myH2dStm.fire) {
        rD2hPayload.src := myH2dStm.src
      }
      rH2dReady := True
      ram.io.wrAddr := (
        rSavedH2dPayload.burstAddr(
          rWrBurstCnt,
          incrBurstCnt=false,
        )(myRamAddrRange)
      )
      ram.io.wrData := myH2dStm.data.asBits
      ram.io.wrByteEn := myH2dStm.byteEn.asBits

      when (myH2dStm.fire) {
        ram.io.wrEn := True
        rWrBurstCnt := rWrBurstCnt + 1
        when (myH2dStm.burstLast) {
          rState := State.WRITE_BURST_POST_1
          rH2dReady := False
        }
      }
    }
    is (State.WRITE_BURST_POST_1) {
      //myH2dStm.ready := False
      rH2dReady := False
      rD2hValid := True
      rWrBurstCnt := 0x0
      when (myD2hFifo.io.push.fire) {
        rD2hValid := False
        rState := State.WAIT_D2H_FIFO_EMPTY
      }
    }
    is (State.WAIT_D2H_FIFO_EMPTY) {
      doInitRdBurstCnt()
      rD2hValid := False
      when (myD2hFifo.io.occupancy === 0) {
        rState := State.IDLE
      }
    }
  }
}

object LcvBusMemSpinalConfig {
  def spinal = SpinalConfig(
    targetDirectory="hw/gen",
    defaultConfigForClockDomains=ClockDomainConfig(
      resetActiveLevel=HIGH,
      //resetKind=BOOT,
    )
  )
}


case class LcvBusMemSimDut(
  cfg: LcvBusMemConfig=LcvBusMemTestConfig.cfg,
) extends Component {
  //--------
  val io = new Bundle {
  }
  //--------
  //val memCfg = LcvBusMemTestConfig.cfg

  val myMem = LcvBusMem(cfg=cfg)
  val myMemTester = LcvBusDeviceRamTester(
    cfg=LcvBusDeviceRamTesterConfig(
      busCfg=cfg.busCfg,
      kind=(
        LcvBusDeviceRamTesterKind.DualBurstRandDataSemiRandAddr
        //(
        //  optNonCoherentCacheSetWidth=(
        //    //None
        //    Some(8)
        //  )
        //)
        //LcvBusDeviceRamTesterKind.DualBurstRandData
        //LcvBusDeviceRamTesterKind.NoBurstRandData
      ),
    )
  )
  myMem.io.bus <> myMemTester.io.busVec.head
}

object LcvBusMemTestConfig {
  val depth = 1024
  val cfg = LcvBusMemConfig(
    busCfg=LcvBusConfig(
      mainCfg=LcvBusMainConfig(
        dataWidth=32,
        addrWidth=32,
        //allowBurst=true,
        burstKind=LcvBusBurstKind.Linear,
        burstAlwaysMaxSize=true,
        srcWidth=1,
        haveByteEn=false,
        keepByteSize=false,
      ),
      cacheCfg=None,
    ),
    depth=depth,
    initBigInt=Some(Array.fill(depth)(BigInt(0)))
  )
}
object LcvBusMemToVerilog extends App {
  LcvBusMemSpinalConfig.spinal.generateVerilog{
    LcvBusMem(cfg=LcvBusMemTestConfig.cfg)
  }
}

object LcvBusMemSim extends App {
  def clkRate = 100.0 MHz
  val simSpinalConfig = SpinalConfig(
    defaultClockDomainFrequency=FixedFrequency(clkRate)
  )
  SimConfig
    .withConfig(config=simSpinalConfig)
    .withFstWave
    .compile(
      //LcvSdramSimDut(clkRate=clkRate)
      LcvBusMemSimDut()
    )
    .doSim { dut =>
      dut.clockDomain.forkStimulus(period=10)
      def simNumClks = (
        200000
      )
      for (idx <- 0 until simNumClks) {
        dut.clockDomain.waitRisingEdge()
      }
      simSuccess()
    }
}
