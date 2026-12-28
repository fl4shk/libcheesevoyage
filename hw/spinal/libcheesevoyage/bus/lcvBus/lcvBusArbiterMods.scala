package libcheesevoyage.bus.lcvBus

import scala.collection.immutable
import scala.collection.mutable._
import spinal.core._
import spinal.core.formal._
import spinal.core.sim._
import spinal.lib._
import spinal.lib.misc.pipeline._

sealed trait LcvBusArbiterKind
object LcvBusArbiterKind {
  case object Priority extends LcvBusArbiterKind
  case object RoundRobin extends LcvBusArbiterKind
  //case object ClzRoundRobin extends LcvBusArbiterKind
}

case class LcvBusArbiterConfig(
  busCfg: LcvBusConfig,
  //mmapCfg: LcvBusMemMapConfig,
  numHosts: Int,
  //isPriority: Boolean,
  kind: LcvBusArbiterKind,
  noBurstsMaxNumOutstandingTxns: Int=8,
) {
  //val busCfg = mmapCfg.busCfg
}

case class LcvBusArbiterIo(
  cfg: LcvBusArbiterConfig
) extends Bundle {
  //val en = (
  //  cfg.kind == LcvBusArbiterKind.Priority
  //  && cfg.busCfg.allowBurst
  //) generate (
  //  in(Bool())
  //)
  //val softReset = (
  //  in(Bool())
  //)
  val forceHost = 
  (
    //cfg.kind == LcvBusArbiterKind.Priority
    //cfg.busCfg.allowBurst
    cfg.busCfg.burstKind == LcvBusBurstKind.Linear
  ) generate 
  (
    //in(Bool())
    slave(Flow(
      UInt(log2Up(cfg.numHosts) bits)
    ))
  )
  val hostVec = (
    Vec[LcvBusIo]{
      val tempArr = new ArrayBuffer[LcvBusIo]()
      for (idx <- 0 until cfg.numHosts) {
        tempArr += LcvBusIo(cfg=cfg.busCfg)
      }
      tempArr
    }
  )
  for (host <- hostVec.view) {
    slave(host)
  }
  val dev = (
    master(LcvBusIo(cfg=cfg.busCfg))
  )
}

case class LcvBusArbiter(
  cfg: LcvBusArbiterConfig
) extends Component {
  //--------
  //require(
  //  cfg.kind match {
  //    case LcvBusArbiterKind.Priority => true
  //    case _ => false
  //  }
  //)
  //--------
  // priority (bitscan) bus arbiter
  val io = LcvBusArbiterIo(cfg=cfg)
  //--------
  io.dev.d2hBus.ready := False
  io.dev.h2dBus.valid := False
  io.dev.h2dBus.payload := (
    io.dev.h2dBus.payload.getZero
  )
  for (
    //hostIdx <- 0 until cfg.numHosts
    host <- io.hostVec
  ) {
    //val host.h2dBus = io.hostVec(hostIdx).h2dBus
    //val host.d2hBus = io.hostVec(hostIdx).d2hBus
    host.d2hBus.valid := False
    host.d2hBus.payload := (
      host.d2hBus.payload.getZero
    )
    host.h2dBus.ready := False
  }
  //--------
  //val rArbitCnt = (
  //  Reg(UInt(log2Up(cfg.numHosts) bits))
  //  init(0x0)
  //)
  //val host.h2dBus = io.hostVec(rArbitCnt).h2dBus
  //val host.d2hBus = io.hostVec(rArbitCnt).d2hBus
  def bitscan(
    x: UInt
  ): UInt = (
    x & (-x.asSInt).asUInt
  )
  val myCurrHostValidVec = (
    cfg.kind == LcvBusArbiterKind.Priority
  ) generate (
    Vec.fill(cfg.numHosts)(
      Bool()
    )
  )
  val myPriorityVec = (
    cfg.kind == LcvBusArbiterKind.Priority
  ) generate (
    Vec.fill(cfg.numHosts)(
      Bool()
    )
  )
  val myPriorityFindFirst = (
    cfg.kind == LcvBusArbiterKind.Priority
    //&& cfg.busCfg.allowBurst
  ) generate (
    myPriorityVec.sFindFirst(_ === True)
  )
  if (cfg.kind == LcvBusArbiterKind.Priority) {
    for (hostIdx <- 0 until io.hostVec.size) {
      myCurrHostValidVec(hostIdx) := io.hostVec(hostIdx).h2dBus.valid
    }
    myPriorityVec.assignFromBits(
      // this is a bitscan arbiter, which acts as a priority arbiter
      (
        //myCurrHostValidVec.asBits.asUInt
        //& ~(myCurrHostValidVec.asBits.asUInt - 1)

        //myCurrHostValidVec.asBits.asUInt
        //& (-myCurrHostValidVec.asBits.asSInt).asUInt
        bitscan(myCurrHostValidVec.asBits.asUInt)
      ).asBits
    )
  }

  val nextHostIdx = UInt(log2Up(cfg.numHosts) bits)
  val rHostIdx = (
    RegNext(nextHostIdx, init=nextHostIdx.getZero)
  )
  if (cfg.kind == LcvBusArbiterKind.Priority) {
    //if (cfg.busCfg.allowBurst) {
    //  when (io.en) {
    //    nextHostIdx := rHostIdx
    //  } otherwise {
    //    nextHostIdx := 0x0
    //  }
    //} else {
      nextHostIdx := rHostIdx
    //}
  } else {
    nextHostIdx := rHostIdx
  }


  //val rHostIdxValid = (
  //  cfg.kind == LcvBusArbiterKind.Priority
  //) generate (
  //  Reg(Bool(), init=False)
  //)

  def host = io.hostVec(rHostIdx)

  //def prevHost = io.hostVec(RegNext(rArbitCnt, init=rArbitCnt.getZero))

  val rSeenHostH2dFireEtc = (
    Vec.fill(3)(
      Reg(Bool(), init=False)
    )
  )
  def maybeSetSeenHostH2dFireEtc(
    idx: Int
  ): Unit = {
    if (idx == 0) {
      when (
        //RegNext(host.h2dBus.valid, init=False)
        host.h2dBus.valid
        && host.h2dBus.ready
      ) {
        rSeenHostH2dFireEtc(idx) := True
      }
    } else if (idx == 1) {
      when (
        //RegNext(host.h2dBus.valid, init=False)
        host.h2dBus.valid
        && host.h2dBus.ready
      ) {
        rSeenHostH2dFireEtc(idx) := True
      }
    } else if (idx == 2) {
      when (
        //RegNext(host.h2dBus.valid, init=False)
        host.h2dBus.valid
        && host.h2dBus.ready
        //&& RegNext(host.h2dBus.burstLast, init=False)
        && host.h2dBus.burstLast
      ) {
        rSeenHostH2dFireEtc(idx) := True
      }
    } else {
      require(false)
    }
  }

  def doCalcHostIdx(seenHostH2dFireEtcIdx: Option[Int]): Unit = {
    seenHostH2dFireEtcIdx match {
      case Some(myIdx) => {
        rSeenHostH2dFireEtc(myIdx) := False
      }
      case None => {
      }
    }

    cfg.kind match {
      case LcvBusArbiterKind.Priority => {
        when (
          //io.en
          //&& 
          myPriorityFindFirst._1
        ) {
          nextHostIdx := myPriorityFindFirst._2
        } otherwise {
          nextHostIdx := rHostIdx //0x0
        }
      }
      case LcvBusArbiterKind.RoundRobin => {
        if ((1 << log2Up(cfg.numHosts)) == cfg.numHosts) {
          nextHostIdx := rHostIdx + 1
        } else {
          when (rHostIdx + 1 < cfg.numHosts) {
            nextHostIdx := rHostIdx + 1
          } otherwise {
            nextHostIdx := 0x0
          }
        }
      }
    }
  }

  object AllowBurstNonPrioState
  extends SpinalEnum(defaultEncoding=binarySequential) {
    val
      IDLE,
      NON_BURST,
      READ_BURST,
      WRITE_BURST
      = newElement();
  }
  //val rSoftResetState = Reg(Bool(), init=False)
  //when (io.softReset) {
  //  rSoftResetState := True
  //}
  val myAllowBurstNonPriorityArea = (
    //cfg.busCfg.allowBurst
    cfg.busCfg.burstKind == LcvBusBurstKind.Linear
    && cfg.kind != LcvBusArbiterKind.Priority
  ) generate new Area {
    val rSavedForceHost = {
      val temp = Reg(cloneOf(io.forceHost))
      temp.init(temp.getZero)
      temp
    }
    when (io.forceHost.fire) {
      rSavedForceHost := io.forceHost
    }

    val rState = (
      Reg(AllowBurstNonPrioState())
      init(AllowBurstNonPrioState.IDLE)
    )
    switch (rState) {
      is (AllowBurstNonPrioState.IDLE) {
        //rSeenHostH2dFireEtc.foreach(_ := False)
        switch (
          //RegNext(
            //(io.softReset || rSoftResetState)
            //(io.forceHost.fire || rForceHostState.fire)
            io.forceHost.fire
            ## rSavedForceHost.fire
            ## host.h2dBus.valid
            ## host.h2dBus.burstFirst
            ## host.h2dBus.isWrite
          //)
          //init(0x0)
        ) {
          is (
            M"0010-"
            //M"10-"
          ) {
            // either read or write, but *NOT* a burst
            rState := AllowBurstNonPrioState.NON_BURST
          }
          is (
            M"00110"
            //M"110"
          ) {
            // read burst
            rState := AllowBurstNonPrioState.READ_BURST
          }
          is (
            M"00111"
            //M"111"
          ) {
            // write burst
            rState := AllowBurstNonPrioState.WRITE_BURST
          }
          is (M"1----") {
            //// soft reset
            ////rSoftResetState := False
            // forced host: non-saved
            nextHostIdx := io.forceHost.payload//0x0
            rSavedForceHost.valid := False
          }
          is (M"01---") {
            // forced host: saved
            nextHostIdx := rSavedForceHost.payload
            rSavedForceHost.valid := False
          }
          default {
            // the current host is not requesting a transaction
            doCalcHostIdx(None)
          }
        }
        //when (io.softReset) {
        //}
      }
      is (AllowBurstNonPrioState.NON_BURST) {
        when (!rSeenHostH2dFireEtc(0)) {
          io.dev.h2dBus << host.h2dBus 
          maybeSetSeenHostH2dFireEtc(0)
        }
        host.d2hBus << io.dev.d2hBus
        //when (
        //  RegNext(host.h2dBus.valid, init=False)
        //  && host.h2dBus.ready
        //) {
        //  rSeenHostH2dFireEtc(0) := True
        //}
        when (
          rSeenHostH2dFireEtc(0)
          //&& RegNext(host.d2hBus.valid, init=False)
          && host.d2hBus.valid
          && host.d2hBus.ready
        ) {
          rState := AllowBurstNonPrioState.IDLE
          doCalcHostIdx(Some(0))
        }
      }
      is (AllowBurstNonPrioState.READ_BURST) {
        when (!rSeenHostH2dFireEtc(1)) {
          io.dev.h2dBus << host.h2dBus 
          maybeSetSeenHostH2dFireEtc(1)
        }
        host.d2hBus << io.dev.d2hBus

        //when (
        //  RegNext(host.h2dBus.valid, init=False)
        //  && host.h2dBus.ready
        //) {
        //  rSeenHostH2dFireEtc(1) := True
        //}

        when (
          rSeenHostH2dFireEtc(1)
          //&& RegNext(host.d2hBus.valid, init=False)
          && host.d2hBus.valid
          && host.d2hBus.ready
          //&& RegNext(host.d2hBus.burstLast, init=False)
          && host.d2hBus.burstLast
        ) {
          rState := AllowBurstNonPrioState.IDLE
          doCalcHostIdx(Some(1))
        }
      }
      is (AllowBurstNonPrioState.WRITE_BURST) {
        when (!rSeenHostH2dFireEtc(2)) {
          io.dev.h2dBus << host.h2dBus 
          maybeSetSeenHostH2dFireEtc(2)
        }
        host.d2hBus << io.dev.d2hBus

        //when (
        //  RegNext(host.h2dBus.valid, init=False)
        //  && host.h2dBus.ready
        //  && RegNext(host.h2dBus.burstLast, init=False)
        //) {
        //  rSeenHostH2dFireEtc(2) := True
        //}

        when (
          rSeenHostH2dFireEtc(2)
          //&& RegNext(host.d2hBus.valid, init=False)
          && host.d2hBus.valid
          && host.d2hBus.ready
          //&& RegNext(host.d2hBus.burstLast, init=False)
        ) {
          rState := AllowBurstNonPrioState.IDLE
          doCalcHostIdx(Some(2))
        }
      }
    }
  }

  object AllowBurstPrioState
  extends SpinalEnum(defaultEncoding=binaryOneHot) {
    val
      START_NEW_HOST_IDX_ETC,
      MAIN_NON_BURST,
      MAIN_BURST,
      CHANGED_HOST_IDX_ETC_WAIT_REMAINING_D2H_RESPONSES
      = newElement();
  }
  val myAllowBurstPriorityArea = (
    //cfg.busCfg.allowBurst
    cfg.busCfg.burstKind == LcvBusBurstKind.Linear
    && cfg.kind == LcvBusArbiterKind.Priority
  ) generate new Area {
    val rState = (
      Reg(AllowBurstPrioState())
      init(AllowBurstPrioState.START_NEW_HOST_IDX_ETC)
    )

    val rSavedH2dSendData = {
      val temp = Reg(LcvBusH2dPayload(cfg=cfg.busCfg))
      temp.init(temp.getZero)
      temp
    }

    val rSavedHostIdx = (
      Reg(UInt(log2Up(cfg.numHosts) bits))
      init(0x0)
    )

    val rTxnCnt = (
      Reg(UInt(log2Up(cfg.noBurstsMaxNumOutstandingTxns + 1) bits))
      init(0x0)
    )

    //val rSavedIsWrite = Reg(Bool())
    val rSeenH2dLastFire = Reg(Bool())
    val rSeenD2hLastFire = Reg(Bool())

    def doConnectNonBurst(
      whichBusIsH2d: Boolean,
      hostIdx: Int,
    ): Unit = {
      //val dev.h2dBus = io.devVec(hostIdx).h2dBus
      def host = io.hostVec(hostIdx)
      if (whichBusIsH2d) {
        io.dev.h2dBus << host.h2dBus
      } else {
        //io.host.d2hBus << dev.d2hBus
        host.d2hBus << io.dev.d2hBus

        switch (
          //dev.h2dBus.ready
          host.h2dBus.fire
          ## host.d2hBus.fire
        ) {
          is (
            //B"10"
            0x2
          ) {
            // dev.h2dBus.fire, !dev.d2hBus.fire
            rTxnCnt := rTxnCnt + 1
          }
          is (
            //B"01"
            0x1
          ) {
            rTxnCnt := rTxnCnt - 1
          }
          default {
          }
        }
      }
    }
    def doConnectBurst(
      whichBusIsH2d: Boolean,
      hostIdx: Int,
    ): Unit = {
      def host = io.hostVec(hostIdx)

      if (whichBusIsH2d) {
        when (
          host.h2dBus.fire
          && host.h2dBus.burstLast
        ) {
          rSeenH2dLastFire := True
        }
        io.dev.h2dBus << host.h2dBus.haltWhen(rSeenH2dLastFire)
      } else {
        when (
          io.dev.d2hBus.fire
          && (
            //rSavedH2dSendData.isWrite
            //|| 
            io.dev.d2hBus.burstLast
          )
        ) {
          rSeenD2hLastFire := True
        }
        val myTempD2hStm = io.dev.d2hBus.haltWhen(rSeenD2hLastFire)
        host.d2hBus << myTempD2hStm

        //myTempD2hStm.translateInto(
        //  host.d2hBus
        //)(
        //  dataAssignment=(outp, inp) => {
        //    outp := inp
        //    outp.burstLast.allowOverride
        //    outp.burstLast := (
        //      rSavedH2dSendData.isWrite
        //      || myTempD2hStm.burstLast
        //    )
        //  }
        //)
      }
    }

    when (
      //rState === AllowBurstPrioState.MAIN_NON_BURST
      rState.asBits(
        //1
        AllowBurstPrioState.MAIN_NON_BURST.position
      )
      //&& io.host.h2dBus.valid
      //&& (
      //  (
      //    rSavedH2dAddrSlice
      //    =/= io.host.h2dBus.addr(cfg.addrSliceRange)
      //  )
      //)
      && (
        myPriorityFindFirst._1
        && (
          myPriorityFindFirst._2
          =/= rSavedHostIdx
        )
      )
    ) {
      rState := (
        AllowBurstPrioState
        .CHANGED_HOST_IDX_ETC_WAIT_REMAINING_D2H_RESPONSES
      )
    }
    when (
      //rState === AllowBurstPrioState.MAIN_BURST
      rState.asBits(
        //2
        AllowBurstPrioState.MAIN_BURST.position
      )
      && rSeenH2dLastFire
      && rSeenD2hLastFire
    ) {
      rState := AllowBurstPrioState.START_NEW_HOST_IDX_ETC
      rSeenH2dLastFire := False
      rSeenD2hLastFire := False
    }

    def outerDoConnect(
      whichBusIsH2d: Boolean,
      isBurst: Boolean,
    ): Unit = {
      switch ({
        val tempStateBitIdx = (
          if (!isBurst) (
            //1
            AllowBurstPrioState.MAIN_NON_BURST.position
          ) else (
            //2
            AllowBurstPrioState.MAIN_BURST.position
          )
        )
        val myTempStateBit = rState.asBits(tempStateBitIdx)
        //stickyHostH2dBurstFirst
        //## 
        (
          (
            if (whichBusIsH2d) (
              //rState === State.MAIN
              //rState.asBits(1)
              //if (!isBurst) (
                myTempStateBit
                //&& (rSavedH2dAddrSlice === stickyHostH2dAddrSlice)
                && (
                  //myPriorityFindFirst._1
                  //&& (
                  //  //myPriorityFindFirst._2
                  //  //=== rSavedHostIdx
                  //  myCurrHostValidVec(
                  //    rSavedHostIdx
                  //  )
                  //)
                  myCurrHostValidVec(
                    rSavedHostIdx
                  )
                )
              //) else (
              //  myTempStateBit
              //)
            ) else (
              //rState === State.MAIN
              //rState.asBits(1)
              myTempStateBit
            )
          )
          ## rSavedHostIdx//rSavedH2dAddrSlice
        )
      }) {
        for (hostIdx <- 0 until cfg.numHosts) {
          is (
            (
              //(1 << (rSavedH2dAddrSlice.getWidth + 0))
              (1 << (rSavedHostIdx.getWidth + 0))
              | hostIdx
            )
          ) {
            if (!isBurst) {
              doConnectNonBurst(
                whichBusIsH2d=whichBusIsH2d,
                hostIdx=hostIdx
              )
            } else { // if (isBurst)
              doConnectBurst(
                whichBusIsH2d=whichBusIsH2d,
                hostIdx=hostIdx
              )
            }
          }
        }
        default {
        }
      }
    }

    outerDoConnect(whichBusIsH2d=true, isBurst=false)
    outerDoConnect(whichBusIsH2d=false, isBurst=false)
    outerDoConnect(whichBusIsH2d=true, isBurst=true)
    outerDoConnect(whichBusIsH2d=false, isBurst=true)
    switch (
      // rState === AllowBurstPrioState.START_NEW_HOST_IDX_ETC
      (
        rState.asBits(
          //0
          AllowBurstPrioState.START_NEW_HOST_IDX_ETC.position
        )
        && myPriorityFindFirst._1
      )
      ## myPriorityFindFirst._2
    ) {
      for (hostIdx <- 0 until cfg.numHosts) {
        is (
          (1 << myPriorityFindFirst._2.getWidth)
          | hostIdx
        ) {
          def host = io.hostVec(hostIdx)
          rSavedHostIdx := hostIdx
          rSavedH2dSendData := host.h2dBus.payload
          when (!host.h2dBus.burstFirst) {
            rState := AllowBurstPrioState.MAIN_NON_BURST
          } otherwise {
            rState := AllowBurstPrioState.MAIN_BURST
          }
        }
      }
    }

    switch (rState) {
      is (AllowBurstPrioState.START_NEW_HOST_IDX_ETC) {
        //when (io.host.h2dBus.valid) {
        //  rSavedH2dAddrSlice := io.host.h2dBus.addr(cfg.addrSliceRange)
        //}
        //switch (
        //  io.host.h2dBus.valid
        //  ## io.host.h2dBus.burstFirst
        //) {
        //  is (M"10") {
        //    rState := AllowBurstPrioState.MAIN_NON_BURST
        //  }
        //  is (M"11") {
        //    rState := AllowBurstPrioState.MAIN_BURST
        //  }
        //}
        //rSavedIsWrite := io.host.h2dBus.isWrite
        rSeenH2dLastFire := False
        rSeenD2hLastFire := False
      }
      is (AllowBurstPrioState.MAIN_NON_BURST) {
      }
      is (AllowBurstPrioState.MAIN_BURST) {
      }
      is (
        AllowBurstPrioState
        .CHANGED_HOST_IDX_ETC_WAIT_REMAINING_D2H_RESPONSES
      ) {
        //def dev = io.devVec(rSavedH2dAddrSlice)
        switch (
          //(rTxnCnt > 0)
          rTxnCnt.orR // same as `rTxn =/= 0`
          //rTxnCnt
          ## rSavedHostIdx//rSavedH2dAddrSlice
        ) {
          for (hostIdx <- 0 until cfg.numHosts) {
            is (
              //B"1'b1"
              //## U(s"${rSavedH2dAddrSlice.getWidth}'d${hostIdx}")
              //(1 << rSavedH2dAddrSlice.getWidth)
              (1 << rSavedHostIdx.getWidth)
              | hostIdx
            ) {
              //def dev = io.devVec(hostIdx)
              def host = io.hostVec(hostIdx)
              host.d2hBus << io.dev.d2hBus
              when (io.dev.d2hBus.fire) {
                rTxnCnt := rTxnCnt - 1
              }
            }
          }
          default {
            rState := AllowBurstPrioState.START_NEW_HOST_IDX_ETC
          }
        }
        //when (rTxnCnt === 0) {
        //}
      }
    }
  }

  //object NoBurstsPrioState
  //extends SpinalEnum(defaultEncoding=binaryOneHot) {
  //  val
  //    START_NEW_HOST_IDX_ETC,
  //    MAIN,
  //    CHANGED_HOST_IDX_ETC_WAIT_REMAINING_D2H_RESPONSES
  //    = newElement();
  //}
  //val myNoBurstsPriorityArea = (
  //  !cfg.busCfg.allowBurst
  //  && cfg.kind == LcvBusArbiterKind.Priority
  //) generate new Area {
  //  val rSavedHostIdx = (
  //    Reg(cloneOf(nextHostIdx))
  //    init(nextHostIdx.getZero)
  //  )
  //  val rTxnCnt = (
  //    Reg(UInt(log2Up(cfg.noBurstsMaxNumOutstandingTxns + 1) bits))
  //    init(0x0)
  //  )

  //  def doConnect(
  //    whichBusIsH2d: Boolean,
  //    hostIdx: Int,
  //  ): Unit = {
  //    def host = io.hostVec(hostIdx)

  //    if (whichBusIsH2d) {
  //      //host.d2hBus << io.dev.d2hBus

  //      io.dev.h2dBus << host.h2dBus

  //      switch (
  //        host.h2dBus.fire
  //        ## host.d2hBus.fire
  //      ) {
  //        is (
  //          //B"10"
  //          0x2
  //        ) {
  //          // dev.h2dBus.fire, !dev.d2hBus.fire
  //          rTxnCnt := rTxnCnt + 1
  //        }
  //        is (
  //          //B"01"
  //          0x1
  //        ) {
  //          rTxnCnt := rTxnCnt - 1
  //        }
  //        default {
  //        }
  //      }
  //    } else {
  //      host.d2hBus << io.dev.d2hBus
  //      //host.d2hBus << io.dev.d2hBus

  //      //switch (
  //      //  io.dev.h2dBus.fire
  //      //  ## io.dev.d2hBus.fire
  //      //) {
  //      //  is (
  //      //    //B"10"
  //      //    0x2
  //      //  ) {
  //      //    // dev.h2dBus.fire, !dev.d2hBus.fire
  //      //    rTxnCnt := rTxnCnt + 1
  //      //  }
  //      //  is (
  //      //    //B"01"
  //      //    0x1
  //      //  ) {
  //      //    rTxnCnt := rTxnCnt - 1
  //      //  }
  //      //  default {
  //      //  }
  //      //}
  //    }
  //  }

  //  //val stickyHostIdx = cloneOf(nextHostIdx)
  //  //stickyHostIdx := (
  //  //  RegNext(
  //  //    stickyHostIdx,
  //  //    init=stickyHostIdx.getZero
  //  //  )
  //  //)
  //  //when (io.host.h2dBus.valid) {
  //  //  stickyHostIdx := io.host.h2dBus.addr(cfg.addrSliceRange)
  //  //}


  //  val rState = (
  //    Reg(NoBurstsPrioState())
  //    init(NoBurstsPrioState.START_NEW_HOST_IDX_ETC)
  //  )

  //  when (
  //    //rState === State.MAIN
  //    rState.asBits(1)
  //    && (
  //      //nextHostIdx
  //      myPriorityFindFirst._1
  //      && (
  //        myPriorityFindFirst._2
  //        =/= rSavedHostIdx
  //      )
  //    )
  //    //&& (
  //    //  Vec(
  //    //    io.hostVec.map(item => item.h2dBus.valid)
  //    //  ).orR
  //    //)
  //    //&& io.host.h2dBus.valid
  //    //&& (
  //    //  //rSavedHostIdx
  //    //  //=/= rHostIdx//io.host.h2dBus.addr(cfg.addrSliceRange)
  //    //  //=/= rPrevHostH2dAddrSlice
  //    //)
  //  ) {
  //    rState := (
  //      NoBurstsPrioState
  //      .CHANGED_HOST_IDX_ETC_WAIT_REMAINING_D2H_RESPONSES
  //    )
  //  }


  //  def outerDoConnect(
  //    whichBusIsH2d: Boolean
  //  ): Unit = {
  //    switch (
  //      (
  //        if (whichBusIsH2d) (
  //          //rState === State.MAIN
  //          rState.asBits(1)
  //          //&& (rSavedH2dAddrSlice === stickyHostH2dAddrSlice)
  //          //&& (nextHostIdx === rSavedHostIdx)
  //          && myPriorityFindFirst._1
  //          && (
  //            myPriorityFindFirst._2
  //            === rSavedHostIdx
  //          )
  //        ) else (
  //          //rState === State.MAIN
  //          rState.asBits(1)
  //        )
  //      )
  //      ## rSavedHostIdx//rSavedH2dAddrSlice
  //    ) {
  //      for (hostIdx <- 0 until cfg.numHosts) {
  //        is (
  //          (
  //            (1 << (rSavedHostIdx.getWidth + 0))
  //            | hostIdx
  //          )
  //        ) {
  //          doConnect(
  //            whichBusIsH2d=whichBusIsH2d,
  //            hostIdx=hostIdx
  //          )
  //        }
  //      }
  //      default {
  //      }
  //    }
  //  }
  //  outerDoConnect(whichBusIsH2d=true)
  //  outerDoConnect(whichBusIsH2d=false)

  //  when (
  //    //rState === NoBurstsPrioState.START_NEW_HOST_IDX_ETC
  //    rState.asBits(0)
  //    && myPriorityFindFirst._1
  //  ) {
  //    rSavedHostIdx := myPriorityFindFirst._2
  //    rState := NoBurstsPrioState.MAIN
  //  }

  //  switch (rState) {
  //    is (NoBurstsPrioState.START_NEW_HOST_IDX_ETC) {
  //      //when (myPriorityFindFirst._1) {
  //      //  rSavedHostIdx := myPriorityFindFirst._2
  //      //  rState := NoBurstsPrioState.MAIN
  //      //}
  //      ////doCalcHostIdx(None)
  //    }
  //    is (NoBurstsPrioState.MAIN) {
  //    }
  //    is (
  //      NoBurstsPrioState
  //      .CHANGED_HOST_IDX_ETC_WAIT_REMAINING_D2H_RESPONSES
  //    ) {
  //      switch (
  //        //(rTxnCnt > 0)
  //        rTxnCnt.orR // same as `rTxn =/= 0`
  //        //rTxnCnt
  //        ## rSavedHostIdx
  //      ) {
  //        for (hostIdx <- 0 until cfg.numHosts) {
  //          is (
  //            //B"1'b1"
  //            //## U(s"${rSavedH2dAddrSlice.getWidth}'d${hostIdx}")
  //            (1 << rSavedHostIdx.getWidth)
  //            | hostIdx
  //          ) {
  //            //def dev = io.devVec(hostIdx)
  //            def host = io.hostVec(hostIdx)
  //            host.d2hBus << io.dev.d2hBus
  //            when (host.d2hBus.fire) {
  //              rTxnCnt := rTxnCnt - 1
  //            }
  //          }
  //        }
  //        default {
  //          rState := NoBurstsPrioState.START_NEW_HOST_IDX_ETC
  //        }
  //      }
  //    }
  //  }
  //}

  val myNoBurstsArea = (
    //!cfg.busCfg.allowBurst
    cfg.busCfg.burstKind == LcvBusBurstKind.NoBurst
    //&& cfg.kind != LcvBusArbiterKind.Priority
  ) generate new Area {
    //--------
    switch (
      (
        Cat(
          host.h2dBus.valid
          || rSeenHostH2dFireEtc(0)
        )
      )
      //## host.h2dBus.isWrite
    ) {
      is (
        //M"10"
        M"1"
      ) {
        when (!rSeenHostH2dFireEtc(0)) {
          io.dev.h2dBus << host.h2dBus 
          maybeSetSeenHostH2dFireEtc(0)
        }
        host.d2hBus << io.dev.d2hBus
        //when (
        //  RegNext(host.h2dBus.valid, init=False)
        //  && host.h2dBus.ready
        //) {
        //  rSeenHostH2dFireEtc(0) := True
        //}
        when (
          rSeenHostH2dFireEtc(0)
          //&& RegNext(host.d2hBus.valid, init=False)
          && host.d2hBus.valid
          && host.d2hBus.ready
        ) {
          //rAllowBurstState := AllowBurstState.IDLE
          doCalcHostIdx(Some(0))
        }
      }
      //is (M"11") {
      //}
      default {
        // the current host is not requesting a transaction
        doCalcHostIdx(None)
      }
    }
    //--------
  }
}

//private[libcheesevoyage] case class LcvBusArbiterRoundRobin(
//  cfg: LcvBusArbiterConfig
//) extends Component {
//  // round robin bus arbiter
//  require(
//    cfg.kind match {
//      case LcvBusArbiterKind.RoundRobin(_) => true
//      case _ => false
//    }
//  )
//
//  val io = LcvBusArbiterIo(cfg=cfg)
//
//  io.dev.d2hBus.ready := False
//  io.dev.h2dBus.valid := False
//  io.dev.h2dBus.payload := (
//    io.dev.h2dBus.payload.getZero
//  )
//  for (
//    //hostIdx <- 0 until cfg.numHosts
//    host <- io.hostVec
//  ) {
//    //val host.h2dBus = io.hostVec(hostIdx).h2dBus
//    //val host.d2hBus = io.hostVec(hostIdx).d2hBus
//    host.d2hBus.valid := False
//    host.d2hBus.payload := (
//      host.d2hBus.payload.getZero
//    )
//    host.h2dBus.ready := False
//  }
//
//  val rArbitCnt = (
//    Reg(UInt(log2Up(cfg.numHosts) bits))
//    init(0x0)
//  )
//  //val host.h2dBus = io.hostVec(rArbitCnt).h2dBus
//  //val host.d2hBus = io.hostVec(rArbitCnt).d2hBus
//  def host = io.hostVec(rArbitCnt)
//  //def prevHost = io.hostVec(RegNext(rArbitCnt, init=rArbitCnt.getZero))
//
//  val rSeenHostH2dFireEtc = (
//    Vec.fill(3)(
//      Reg(Bool(), init=False)
//    )
//  )
//  def maybeSetSeenHostH2dFireEtc(
//    idx: Int
//  ): Unit = {
//    if (idx == 0) {
//      when (
//        //RegNext(host.h2dBus.valid, init=False)
//        host.h2dBus.valid
//        && host.h2dBus.ready
//      ) {
//        rSeenHostH2dFireEtc(idx) := True
//      }
//    } else if (idx == 1) {
//      when (
//        //RegNext(host.h2dBus.valid, init=False)
//        host.h2dBus.valid
//        && host.h2dBus.ready
//      ) {
//        rSeenHostH2dFireEtc(idx) := True
//      }
//    } else if (idx == 2) {
//      when (
//        //RegNext(host.h2dBus.valid, init=False)
//        host.h2dBus.valid
//        && host.h2dBus.ready
//        //&& RegNext(host.h2dBus.burstLast, init=False)
//        && host.h2dBus.burstLast
//      ) {
//        rSeenHostH2dFireEtc(idx) := True
//      }
//    } else {
//      require(false)
//    }
//  }
//
//  def doIncrCntEtc(seenHostH2dFireEtcIdx: Option[Int]): Unit = {
//    seenHostH2dFireEtcIdx match {
//      case Some(myIdx) => {
//        rSeenHostH2dFireEtc(myIdx) := False
//      }
//      case None => {
//      }
//    }
//    if ((1 << log2Up(cfg.numHosts)) == cfg.numHosts) {
//      rArbitCnt := rArbitCnt + 1
//    } else {
//      when (rArbitCnt + 1 < cfg.numHosts) {
//        rArbitCnt := rArbitCnt + 1
//      } otherwise {
//        rArbitCnt := 0x0
//      }
//    }
//  }
//
//  object AllowBurstState
//  extends SpinalEnum(defaultEncoding=binarySequential) {
//    val
//      IDLE,
//      NON_BURST,
//      READ_BURST,
//      WRITE_BURST
//      = newElement();
//  }
//  val myAllowBurstArea = (
//    cfg.busCfg.allowBurst
//  ) generate (new Area {
//    val rAllowBurstState = (
//      Reg(AllowBurstState())
//      init(AllowBurstState.IDLE)
//    )
//    switch (rAllowBurstState) {
//      is (AllowBurstState.IDLE) {
//        //rSeenHostH2dFireEtc.foreach(_ := False)
//        switch (
//          //RegNext(
//            host.h2dBus.valid
//            ## host.h2dBus.burstFirst
//            ## host.h2dBus.isWrite
//          //)
//          //init(0x0)
//        ) {
//          is (M"10-") {
//            // either read or write, but *NOT* a burst
//            rAllowBurstState := AllowBurstState.NON_BURST
//            //io.dev.h2dBus << host.h2dBus 
//            ////host.d2hBus << io.dev.d2hBus
//            //maybeSetSeenHostH2dFireEtc(0)
//          }
//          is (M"110") {
//            // read burst
//            rAllowBurstState := AllowBurstState.READ_BURST
//            //io.dev.h2dBus << host.h2dBus 
//            ////host.d2hBus << io.dev.d2hBus
//            //maybeSetSeenHostH2dFireEtc(1)
//          }
//          is (M"111") {
//            // write burst
//            rAllowBurstState := AllowBurstState.WRITE_BURST
//            //io.dev.h2dBus << host.h2dBus 
//            ////host.d2hBus << io.dev.d2hBus
//            //maybeSetSeenHostH2dFireEtc(2)
//          }
//          default {
//            // the current host is not requesting a transaction
//            doIncrCntEtc(None)
//          }
//        }
//      }
//      is (AllowBurstState.NON_BURST) {
//        when (!rSeenHostH2dFireEtc(0)) {
//          io.dev.h2dBus << host.h2dBus 
//          maybeSetSeenHostH2dFireEtc(0)
//        }
//        host.d2hBus << io.dev.d2hBus
//        //when (
//        //  RegNext(host.h2dBus.valid, init=False)
//        //  && host.h2dBus.ready
//        //) {
//        //  rSeenHostH2dFireEtc(0) := True
//        //}
//        when (
//          rSeenHostH2dFireEtc(0)
//          //&& RegNext(host.d2hBus.valid, init=False)
//          && host.d2hBus.valid
//          && host.d2hBus.ready
//        ) {
//          rAllowBurstState := AllowBurstState.IDLE
//          doIncrCntEtc(Some(0))
//        }
//      }
//      is (AllowBurstState.READ_BURST) {
//        when (!rSeenHostH2dFireEtc(1)) {
//          io.dev.h2dBus << host.h2dBus 
//          maybeSetSeenHostH2dFireEtc(1)
//        }
//        host.d2hBus << io.dev.d2hBus
//
//        //when (
//        //  RegNext(host.h2dBus.valid, init=False)
//        //  && host.h2dBus.ready
//        //) {
//        //  rSeenHostH2dFireEtc(1) := True
//        //}
//
//        when (
//          rSeenHostH2dFireEtc(1)
//          //&& RegNext(host.d2hBus.valid, init=False)
//          && host.d2hBus.valid
//          && host.d2hBus.ready
//          //&& RegNext(host.d2hBus.burstLast, init=False)
//          && host.d2hBus.burstLast
//        ) {
//          rAllowBurstState := AllowBurstState.IDLE
//          doIncrCntEtc(Some(1))
//        }
//      }
//      is (AllowBurstState.WRITE_BURST) {
//        when (!rSeenHostH2dFireEtc(2)) {
//          io.dev.h2dBus << host.h2dBus 
//          maybeSetSeenHostH2dFireEtc(2)
//        }
//        host.d2hBus << io.dev.d2hBus
//
//        //when (
//        //  RegNext(host.h2dBus.valid, init=False)
//        //  && host.h2dBus.ready
//        //  && RegNext(host.h2dBus.burstLast, init=False)
//        //) {
//        //  rSeenHostH2dFireEtc(2) := True
//        //}
//
//        when (
//          rSeenHostH2dFireEtc(2)
//          //&& RegNext(host.d2hBus.valid, init=False)
//          && host.d2hBus.valid
//          && host.d2hBus.ready
//          //&& RegNext(host.d2hBus.burstLast, init=False)
//        ) {
//          rAllowBurstState := AllowBurstState.IDLE
//          doIncrCntEtc(Some(2))
//        }
//      }
//    }
//  })
//  val myNoBurstsArea = (
//    !cfg.busCfg.allowBurst
//  ) generate (new Area {
//    switch (
//      Cat(host.h2dBus.valid).asBits
//      //## host.h2dBus.isWrite
//    ) {
//      is (
//        //M"10"
//        M"1"
//      ) {
//        when (!rSeenHostH2dFireEtc(0)) {
//          io.dev.h2dBus << host.h2dBus 
//          maybeSetSeenHostH2dFireEtc(0)
//        }
//        host.d2hBus << io.dev.d2hBus
//        //when (
//        //  RegNext(host.h2dBus.valid, init=False)
//        //  && host.h2dBus.ready
//        //) {
//        //  rSeenHostH2dFireEtc(0) := True
//        //}
//        when (
//          rSeenHostH2dFireEtc(0)
//          //&& RegNext(host.d2hBus.valid, init=False)
//          && host.d2hBus.valid
//          && host.d2hBus.ready
//        ) {
//          //rAllowBurstState := AllowBurstState.IDLE
//          doIncrCntEtc(Some(0))
//        }
//      }
//      //is (M"11") {
//      //}
//      default {
//        // the current host is not requesting a transaction
//        doIncrCntEtc(None)
//      }
//    }
//  })
//}

//case class LcvBusArbiter(
//  cfg: LcvBusArbiterConfig,
//) extends Component {
//  val io = LcvBusArbiterIo(cfg=cfg)
//  val myRoundRobinArea = (
//    cfg.kind match {
//      case LcvBusArbiterKind.RoundRobin(_) => true
//      case _ => false
//    }
//  ) generate (new Area {
//    val myArbiter = LcvBusArbiterRoundRobin(cfg=cfg)
//    myArbiter.io <> io
//  })
//  val myPriorityArea = (
//    cfg.kind match {
//      case LcvBusArbiterKind.Priority => true
//      case _ => false
//    }
//  ) generate (new Area {
//    val myArbiter = LcvBusArbiterPriority(cfg=cfg)
//    myArbiter.io <> io
//  })
//}

object LcvBusArbiterTestSpinalConfig {
  def spinal = SpinalConfig(
    targetDirectory="hw/gen",
    defaultConfigForClockDomains=ClockDomainConfig(
      resetActiveLevel=HIGH,
      //resetKind=BOOT,
    )
  )
}
//object LcvBusArbiterTestToVerilog extends App {
//  LcvBusArbiterTestSpinalConfig.spinal.generateVerilog{
//    //val cfg = LcvBusArbiterConfig(
//    //  mmapCfg=LcvBusMemMapConfig(
//    //    busCfg=LcvBusConfig(
//    //      mainCfg=LcvBusMainConfig(
//    //        dataWidth=32,
//    //        addrWidth=32,
//    //        burstAlwaysMaxSize=true,
//    //        srcWidth=1,
//    //      ),
//    //      cacheCfg=None,
//    //    ),
//    //    addrSliceHi=30,
//    //    addrSliceLo=29,
//    //    optSliceSize=None,
//    //  ),
//    //  numHosts=2,
//    //)
//    val cfg = LcvBusArbiterConfig(
//      busCfg=LcvBusConfig(
//        mainCfg=LcvBusMainConfig(
//          dataWidth=32,
//          addrWidth=32,
//          allowBurst=true,
//          burstAlwaysMaxSize=true,
//          srcWidth=1,
//        ),
//        cacheCfg=None,
//      ),
//      numHosts=2,
//    )
//    LcvBusArbiter(cfg=cfg)
//  }
//}
