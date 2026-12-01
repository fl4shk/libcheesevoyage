package libcheesevoyage.bus.lcvBus

import scala.collection.immutable
import scala.collection.mutable._
import spinal.core._
import spinal.core.formal._
import spinal.core.sim._
import spinal.lib._
import spinal.lib.misc.pipeline._

import libcheesevoyage.math._


case class LcvBusDuplNonBurstWriteViaBurstConfig(
  loBusCfg: LcvBusConfig,
  hiBusBurstKind: LcvBusBurstKind=LcvBusBurstKind.Linear
) {
  require(
    hiBusBurstKind != LcvBusBurstKind.NoBurst
  )
  require(
    hiBusBurstKind == LcvBusBurstKind.Linear,
    "Not yet implemented"
  )
  val hiBusCfg = LcvBusConfig(
    mainCfg=loBusCfg.mainCfg.mkCopyWithAllowingBurst(hiBusBurstKind),
    cacheCfg=loBusCfg.cacheCfg,
  )
}

case class LcvBusDuplNonBurstWriteViaBurstIo(
  cfg: LcvBusDuplNonBurstWriteViaBurstConfig
) extends Bundle {
  //val loBus = slave(LcvBusIo(cfg=cfg.loBusCfg))
  //val hiBus = master(LcvBusIo(cfg=cfg.hiBusCfg))

  val loH2dBus = slave(Stream(LcvBusH2dPayload(cfg=cfg.loBusCfg)))
  val hiH2dBus = master(Stream(LcvBusH2dPayload(cfg=cfg.hiBusCfg)))
}

case class LcvBusDuplNonBurstWriteViaBurst(
  cfg: LcvBusDuplNonBurstWriteViaBurstConfig
) extends Component {
  //--------
  val io = LcvBusDuplNonBurstWriteViaBurstIo(cfg=cfg)
  //--------
  val rBurstCnt = (
    Reg(UInt(cfg.hiBusCfg.burstCntWidth bits))
    init(0x0)
  )

  io.loH2dBus.repeat(
    times=(1 << cfg.hiBusCfg.burstCntWidth)
  )._1.translateInto(io.hiH2dBus)(
    dataAssignment=(outp, inp) => {
      outp.mainNonBurstInfo := inp.mainNonBurstInfo
      outp.addr.allowOverride
      outp.addr := inp.burstAddr(
        someBurstCnt=rBurstCnt,
        incrBurstCnt=false,
      )
      outp.byteEn.allowOverride
      outp.burstCnt := cfg.hiBusCfg.maxBurstSizeMinus1
      outp.burstFirst := !LcvOrR(rBurstCnt)
      outp.burstLast := LcvAndR(rBurstCnt)

      when (
        rBurstCnt
        === cfg.hiBusCfg.addrToBurstCnt(inp.addr)
      ) {
        outp.byteEn := inp.byteEn
      } otherwise {
        outp.byteEn := 0x0
      }
    }
  )
  when (io.hiH2dBus.fire) {
    rBurstCnt := rBurstCnt + 1
  }
  //--------
  //object State
  //extends SpinalEnum(defaultEncoding=binaryOneHot) {
  //}
  //--------
}

case class LcvBusDebursterConfig(
  //mainCfg: LcvBusMainConfig,
  //cacheCfg: Option[LcvBusCacheConfig],
  loBusCfg: LcvBusConfig,
  maxNumOutstandingTxns: Int=8,
) {
  require(
    //loBusCfg.mainCfg.allowBurst
    loBusCfg.mainCfg.burstKind == LcvBusBurstKind.Linear
    || loBusCfg.mainCfg.burstKind == LcvBusBurstKind.Circular
  )

  //val loBusCfg = LcvBusConfig(
  //  mainCfg=mainCfg,
  //  cacheCfg=cacheCfg,
  //)
  val hiBusCfg = LcvBusConfig(
    mainCfg=loBusCfg.mainCfg.mkCopyWithoutAllowingBurst(),
    cacheCfg=loBusCfg.cacheCfg
  )
}

case class LcvBusDebursterIo(
  cfg: LcvBusDebursterConfig
) extends Bundle {
  val loBus = slave(LcvBusIo(cfg=cfg.loBusCfg))
  val hiBus = master(LcvBusIo(cfg=cfg.hiBusCfg))
}

//--------
case class LcvBusDeburster(
  cfg: LcvBusDebursterConfig
) extends Component {
  //--------
  val io = LcvBusDebursterIo(cfg=cfg)
  def loBusCfg = cfg.loBusCfg
  def hiBusCfg = cfg.hiBusCfg
  io.hiBus.h2dBus.addr.allowOverride
  //--------
  object State
  extends SpinalEnum(defaultEncoding=binaryOneHot) {
    val
      IDLE_OR_NON_BURST,
      START_BURST_WAIT_REMAINING_NON_BURST_D2H_RESPONSES,
      //READ_BURST_WAIT_LO_H2D_FIRE,
      READ_BURST_PIPE_1,
      READ_BURST,
      //WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE,
      //WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE_POST,
      //WRITE_BURST_WAIT_FIRST_HI_H2D_FIRE,
      WRITE_BURST_PIPE_1,
      WRITE_BURST
      = newElement();
  }
  val rState = (
    Reg(State())
    init(State.IDLE_OR_NON_BURST)
  )

  def myBurstCntLim = 3//2//3

  val rRdBurstDidFirst = (
    Reg(Bool(), init=False)
  )
  val rRdBurstCnt = (
    Vec.fill(myBurstCntLim)(
      Reg(UInt((loBusCfg.burstCntWidth + 1) bits))
      init(0x0)
    )
  )
  val rWrBurstCnt = (
    Vec.fill(myBurstCntLim)(
      Reg(UInt((loBusCfg.burstCntWidth + 1) bits))
      init(0x0)
    )
  )

  def tempRange = (
    //loBusCfg.burstCntWidth + 1 - 2 downto 0
    rRdBurstCnt(2).high - 1 downto 0
  )

  io.loBus.h2dBus.ready := False
  io.loBus.d2hBus.valid := False
  io.loBus.d2hBus.payload := (
    RegNext(io.loBus.d2hBus.payload, init=io.loBus.d2hBus.payload.getZero)
  )
  io.hiBus.d2hBus.ready := False
  io.hiBus.h2dBus.valid := False
  io.hiBus.h2dBus.payload := (
    RegNext(io.hiBus.h2dBus.payload, init=io.hiBus.h2dBus.payload.getZero)
  )

  def myNonBurstH2dDataAssignmentFunc(
    outp: LcvBusH2dPayload,
    inp: LcvBusH2dPayload,
  ): Unit = {
    outp.mainNonBurstInfo := inp.mainNonBurstInfo
  }
  def myNonBurstD2hDataAssignmentFunc(
    outp: LcvBusD2hPayload,
    inp: LcvBusD2hPayload,
  ): Unit = {
    outp.mainNonBurstInfo := inp.mainNonBurstInfo
    outp.mainBurstInfo := outp.mainBurstInfo.getZero
  }

  val rSavedRdLoH2dPayload = {
    val temp = Reg(LcvBusH2dPayload(cfg=loBusCfg))
    temp.init(temp.getZero)
    temp
  }
  val rSavedWrLoH2dPayload = {
    val temp = Reg(LcvBusH2dPayload(cfg=loBusCfg))
    temp.init(temp.getZero)
    temp
  }

  val rTxnCnt = (
    Reg(UInt(log2Up(cfg.maxNumOutstandingTxns + 1) bits))
    init(0x0)
  )

  def doConnect(
  ): Unit = {
    io.loBus.h2dBus.translateInto(io.hiBus.h2dBus)(
      dataAssignment=myNonBurstH2dDataAssignmentFunc
    )
    io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
      dataAssignment=myNonBurstD2hDataAssignmentFunc
    )

    // at this point, we can just check `io.hiBus.h2dBus.ready` to
    // determine if an h2d bus request is being sent
    // because we know that `io.host.h2dBus.valid === True`
    // from the outer-`switch`.

    // this math here gets rid of the `switch` statement and produces
    // identical results to the `switch` statement.
    // I am not sure this is actually that great of an option but it
    // might be???
    //rTxnCnt := (
    //    rTxnCnt 
    //    + U(
    //      io.hiBus.h2dBus.ready
    //    )
    //    - U(
    //      io.hiBus.d2hBus.fire
    //    )
    //  )

    switch (
      //io.hiBus.h2dBus.ready
      io.hiBus.h2dBus.fire
      ## io.hiBus.d2hBus.fire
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

  //val rSeenRdLoH2dFire = Reg(Bool(), init=False)
  //val rSeenWrLoH2dFire = Reg(Bool(), init=False)

  switch (rState) {
    is (State.IDLE_OR_NON_BURST) {
      when (
        !io.loBus.h2dBus.valid
        || !io.loBus.h2dBus.burstFirst
      ) {
        doConnect()
      }

      when (
        io.loBus.h2dBus.valid
        && io.loBus.h2dBus.burstFirst
      ) {
        rState := State.START_BURST_WAIT_REMAINING_NON_BURST_D2H_RESPONSES
      }
    }
    is (State.START_BURST_WAIT_REMAINING_NON_BURST_D2H_RESPONSES) {
      switch (
        io.loBus.h2dBus.valid
        ## io.loBus.h2dBus.burstFirst
        ## io.loBus.h2dBus.isWrite
        ## LcvOrR(rTxnCnt)//.orR
      ) {
        //is (M"10-") {
        //  io.hiBus << io.loBus
        //}
        is (M"1100") {
          // io.loBus.h2dBus.valid, burstFirst, !isWrite
          rState := (
            //State.READ_BURST_WAIT_LO_H2D_FIRE
            State.READ_BURST_PIPE_1
          )
        }
        is (M"1110") {
          // io.loBus.h2dBus.valid, burstFirst, isWrite
          rState := (
            //State.WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE
            State.WRITE_BURST_PIPE_1
          )
        }
        is (M"---1") {
          //io.loBus.d2hBus << io.hiBus.d2hBus

          io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
            dataAssignment=myNonBurstD2hDataAssignmentFunc
          )
        }
        default {
          //io.hiBus << io.loBus
          //doTranslateH2d()
          //doTranslateD2h()
        }
      }
      when (io.loBus.d2hBus.fire) {
        rTxnCnt := rTxnCnt - 1
      }
    }
    //is (State.READ_BURST_WAIT_LO_H2D_FIRE) {
    //  io.loBus.h2dBus.ready := True
    //  //rSavedRdLoH2dPayload := io.loBus.h2dBus.payload
    //  when (io.loBus.h2dBus.valid) {
    //    rState := State.READ_BURST_PIPE_1
    //  }
    //}
    is (State.READ_BURST_PIPE_1) {
      rSavedRdLoH2dPayload := (
        io.loBus.h2dBus.payload
        //RegNext(
        //  io.loBus.h2dBus.payload,
        //  init=io.loBus.h2dBus.payload.getZero
        //)
      )
      rRdBurstCnt(0) := (
        //RegNext(
        //  io.loBus.h2dBus.burstCnt.resize(rRdBurstCnt(0).getWidth) - 1,
        //  init=rRdBurstCnt(0).getZero
        //)
        //1
        0
      )
      rRdBurstCnt(1) := (
        io.loBus.h2dBus.burstCnt.resize(rRdBurstCnt(1).getWidth) - 1,
      )

      rRdBurstCnt(2)(tempRange) := (
        loBusCfg.burstKind match {
          case LcvBusBurstKind.Linear => (
            rRdBurstCnt(2)(tempRange).getZero
          )
          case LcvBusBurstKind.Circular => {
            io.loBus.h2dBus.addr(
              io.loBus.h2dBus.addr.high downto loBusCfg.burstCntLshift
            ).resize(
              rRdBurstCnt(2)(tempRange).getWidth
            ),
          }
          case _ => {
            require(false)
            rRdBurstCnt(2)(tempRange).getZero
          }
        }
      )

      rRdBurstDidFirst := False

      //rState := State.READ_BURST

      io.loBus.h2dBus.ready := True

      //rSavedRdLoH2dPayload := io.loBus.h2dBus.payload
      when (io.loBus.h2dBus.valid) {
        rState := State.READ_BURST
      }
    }
    is (State.READ_BURST) {
      def rHiH2dBurstCnt = rRdBurstCnt(0)
      def rHiD2hBurstCnt = rRdBurstCnt(1)

      //--------
      // BEGIN: H2D
      when (!rHiH2dBurstCnt.msb) {
        io.hiBus.h2dBus.valid := True
        io.hiBus.h2dBus.mainNonBurstInfo := (
          rSavedRdLoH2dPayload.mainNonBurstInfo
        )
        io.hiBus.h2dBus.addr := rSavedRdLoH2dPayload.burstAddr(
          rRdBurstCnt(2)(tempRange),
          incrBurstCnt=false,
        )
      }

      when (
        !rHiH2dBurstCnt.msb
        && io.hiBus.h2dBus.fire
      ) {
        rHiH2dBurstCnt := rHiH2dBurstCnt + 1
        rRdBurstCnt(2)(tempRange) := rRdBurstCnt(2)(tempRange) + 1
      }
      // END: H2D
      //--------

      // BEGIN: D2H
      io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
        dataAssignment=(outp, inp) => {
          outp.mainNonBurstInfo := inp.mainNonBurstInfo

          //rRdBurstDidFirst := True
          outp.burstLast := rHiD2hBurstCnt.msb
          outp.burstFirst := (
            !rHiD2hBurstCnt.msb && !rRdBurstDidFirst
          )
          outp.burstCnt := 0x0
        }
      )
      //when (!rHiD2hBurstCnt.msb) {
      //  io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
      //    dataAssignment=(outp, inp) => {
      //      outp.mainNonBurstInfo := inp.mainNonBurstInfo

      //      //rRdBurstDidFirst := True
      //      outp.burstLast := False
      //      outp.burstFirst := !rRdBurstDidFirst
      //      outp.burstCnt := 0x0
      //    }
      //  )
      //} otherwise {
      //  //when (io.loBus.d2hBus.fire) {
      //  //  rState := State.IDLE_OR_NON_BURST
      //  //}
      //  io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
      //    dataAssignment=(outp, inp) => {
      //      outp.mainNonBurstInfo := inp.mainNonBurstInfo
      //      outp.burstLast := True
      //      outp.burstFirst := False
      //      outp.burstCnt := 0x0
      //    }
      //  )
      //}

      when (
        !rHiD2hBurstCnt.msb
        && io.hiBus.d2hBus.fire
      ) {
        rHiD2hBurstCnt := rHiD2hBurstCnt - 1
        rRdBurstDidFirst := True
      }

      when (
        rHiD2hBurstCnt.msb
        && io.loBus.d2hBus.fire
      ) {
        rState := State.IDLE_OR_NON_BURST
      }
      // END: D2H
      //--------
      // BEGIN: Old code with less mux-flattening
      //when (!rHiH2dBurstCnt.msb) {
      //  when (io.hiBus.h2dBus.fire) {
      //    rHiH2dBurstCnt := rHiH2dBurstCnt + 1
      //    rRdBurstCnt(2)(tempRange) := rRdBurstCnt(2)(tempRange) + 1
      //  }
      //  io.hiBus.h2dBus.valid := True
      //  io.hiBus.h2dBus.mainNonBurstInfo := (
      //    rSavedRdLoH2dPayload.mainNonBurstInfo
      //  )
      //  io.hiBus.h2dBus.addr := rSavedRdLoH2dPayload.burstAddr(
      //    //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0),
      //    //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0),
      //    rRdBurstCnt(2)(tempRange),
      //    incrBurstCnt=false,
      //  )
      //  //io.loBus.h2dBus.translateInto(io.hiBus.h2dBus)(
      //  //  dataAssignment=(outp, inp) => {
      //  //    outp.mainNonBurstInfo := inp.mainNonBurstInfo
      //  //  }
      //  //)
      //}

      //when (!rHiD2hBurstCnt.msb) {
      //  //io.hiBus.d2hBus.ready := True
      //  when (io.hiBus.d2hBus.fire) {
      //    rHiD2hBurstCnt := rHiD2hBurstCnt - 1
      //    rRdBurstDidFirst := True
      //  }
      //  io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
      //    dataAssignment=(outp, inp) => {
      //      outp.mainNonBurstInfo := inp.mainNonBurstInfo

      //      //rRdBurstDidFirst := True
      //      outp.burstLast := False
      //      outp.burstFirst := !rRdBurstDidFirst
      //      outp.burstCnt := 0x0
      //    }
      //  )
      //} otherwise {
      //  //myD2hWrBurstStm << io.hiBus.d2hBus
      //  when (io.loBus.d2hBus.fire) {
      //    rState := State.IDLE_OR_NON_BURST
      //  }
      //  io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
      //    dataAssignment=(outp, inp) => {
      //      outp.mainNonBurstInfo := inp.mainNonBurstInfo
      //      outp.burstLast := True
      //      outp.burstFirst := False
      //      outp.burstCnt := 0x0
      //    }
      //  )
      //}
      // END: Old code with less mux-flattening
      //--------
    }
    //is (State.WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE) {
    //  io.loBus.h2dBus.ready := True
    //  when (io.loBus.h2dBus.valid) {
    //    rState := State.WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE_POST
    //  }
    //}
    //is (State.WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE_POST) {
    //  rSavedWrLoH2dPayload := (
    //    RegNext(
    //      io.loBus.h2dBus.payload,
    //      init=io.loBus.h2dBus.payload.getZero
    //    )
    //  )
    //  //rWrBurstCnt.foreach(item => {
    //  //  item := RegNext(
    //  //    io.loBus.h2dBus.burstCnt.resize(item.getWidth) - 1,
    //  //    init=item.getZero
    //  //  )
    //  //  //0x0
    //  //})
    //  rWrBurstCnt(0) := (
    //    //RegNext(
    //    //  io.loBus.h2dBus.burstCnt.resize(rWrBurstCnt(0).getWidth) - 1,
    //    //  init=rWrBurstCnt(0).getZero
    //    //)
    //    1
    //    //2
    //  )
    //  rWrBurstCnt(1) := RegNext(
    //    io.loBus.h2dBus.burstCnt.resize(rWrBurstCnt(1).getWidth) - 1,
    //    init=rWrBurstCnt(1).getZero
    //  )
    //  rWrBurstCnt(2)(tempRange) := (
    //    loBusCfg.burstKind match {
    //      case LcvBusBurstKind.Linear => (
    //        //rWrBurstCnt(2)(tempRange).getZero
    //        U(s"${rWrBurstCnt(2)(tempRange).getWidth}'d1")
    //      )
    //      case LcvBusBurstKind.Circular => {
    //        RegNext(
    //          io.loBus.h2dBus.addr(
    //            io.loBus.h2dBus.addr.high downto loBusCfg.burstCntLshift
    //          ).resize(rWrBurstCnt(2)(tempRange).getWidth),
    //          init=rWrBurstCnt(2)(tempRange).getZero
    //        )
    //      }
    //      case _ => {
    //        require(false)
    //        rWrBurstCnt(2)(tempRange).getZero
    //      }
    //    }
    //  )
    //  //rWrBurstCnt(2) := 0
    //  rState := State.WRITE_BURST_WAIT_FIRST_HI_H2D_FIRE
    //}
    //is (State.WRITE_BURST_WAIT_FIRST_HI_H2D_FIRE) {
    //  io.hiBus.h2dBus.valid := True
    //  io.hiBus.h2dBus.mainNonBurstInfo := (
    //    rSavedWrLoH2dPayload.mainNonBurstInfo 
    //  )
    //  def rHiH2dBurstCnt = rWrBurstCnt(0)
    //  io.hiBus.h2dBus.addr := rSavedWrLoH2dPayload.burstAddr(
    //    //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0).getZero,
    //    rWrBurstCnt(2)(tempRange),
    //    incrBurstCnt=false,
    //  )
    //  when (io.hiBus.h2dBus.ready) {
    //    rState := State.WRITE_BURST
    //  }
    //}
    is (State.WRITE_BURST_PIPE_1) {
      rSavedWrLoH2dPayload := io.loBus.h2dBus.payload

      rWrBurstCnt(0) := 0//1
      rWrBurstCnt(1) := (
        io.loBus.h2dBus.burstCnt.resize(rWrBurstCnt(1).getWidth) - 1
      )
      rWrBurstCnt(2)(tempRange) := (
        loBusCfg.burstKind match {
          case LcvBusBurstKind.Linear => (
            //rWrBurstCnt(2)(tempRange).getZero
            //U(s"${rWrBurstCnt(2)(tempRange).getWidth}'d1")
            U(s"${rWrBurstCnt(2)(tempRange).getWidth}'d0")
          )
          case LcvBusBurstKind.Circular => {
            RegNext(
              io.loBus.h2dBus.addr(
                io.loBus.h2dBus.addr.high downto loBusCfg.burstCntLshift
              ).resize(rWrBurstCnt(2)(tempRange).getWidth),
              init=rWrBurstCnt(2)(tempRange).getZero
            )
          }
          case _ => {
            require(false)
            rWrBurstCnt(2)(tempRange).getZero
          }
        }
      )

      //io.loBus.h2dBus.ready := True

      //when (io.loBus.h2dBus.valid) {
      //  rState := State.WRITE_BURST
      //}
      rState := State.WRITE_BURST
    }
    is (State.WRITE_BURST) {
      def rHiH2dBurstCnt = rWrBurstCnt(0)
      def rHiD2hBurstCnt = rWrBurstCnt(1)
      //def rHiD2hRevBurstCnt = rWrBurstCnt(2)

      when (
        !rHiH2dBurstCnt.msb
        && io.hiBus.h2dBus.fire
      ) {
        rHiH2dBurstCnt := rHiH2dBurstCnt + 1
        rWrBurstCnt(2)(tempRange) := rWrBurstCnt(2)(tempRange) + 1
      }

      when (
        !rHiH2dBurstCnt.msb
      ) {
        io.loBus.h2dBus.translateInto(io.hiBus.h2dBus)(
          dataAssignment=(outp, inp) => {
            outp.mainNonBurstInfo := inp.mainNonBurstInfo
            outp.addr := rSavedWrLoH2dPayload.burstAddr(
              //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0),
              rWrBurstCnt(2)(tempRange),
              incrBurstCnt=false,
            )
          }
        )
      }

      when (!rHiD2hBurstCnt.msb) {
        io.hiBus.d2hBus.ready := True
        //when (io.hiBus.d2hBus.fire) {
        //  rHiD2hBurstCnt := rHiD2hBurstCnt - 1
        //}
      } otherwise {
        ////myD2hWrBurstStm << io.hiBus.d2hBus
        //when (io.loBus.d2hBus.fire) {
        //  rState := State.IDLE_OR_NON_BURST
        //}
        io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
          dataAssignment=(outp, inp) => {
            outp.mainNonBurstInfo := inp.mainNonBurstInfo
            outp.burstLast := True
            outp.burstFirst := False
            outp.burstCnt := 0x0
          }
        )
      }

      when (
        !rHiD2hBurstCnt.msb
        && io.hiBus.d2hBus.fire
      ) {
        rHiD2hBurstCnt := rHiD2hBurstCnt - 1
      }

      when (
        rHiD2hBurstCnt.msb
        && io.loBus.d2hBus.fire
      ) {
        rState := State.IDLE_OR_NON_BURST
      }
      //--------
      // BEGIN: Old code with less mux-flattening
      //when (!rHiH2dBurstCnt.msb) {
      //  when (io.hiBus.h2dBus.fire) {
      //    rHiH2dBurstCnt := rHiH2dBurstCnt + 1
      //    rWrBurstCnt(2)(tempRange) := rWrBurstCnt(2)(tempRange) + 1
      //  }
      //  io.loBus.h2dBus.translateInto(io.hiBus.h2dBus)(
      //    dataAssignment=(outp, inp) => {
      //      outp.mainNonBurstInfo := inp.mainNonBurstInfo
      //      outp.addr := rSavedWrLoH2dPayload.burstAddr(
      //        //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0),
      //        rWrBurstCnt(2)(tempRange),
      //        incrBurstCnt=false,
      //      )
      //    }
      //  )
      //}

      //when (!rHiD2hBurstCnt.msb) {
      //  io.hiBus.d2hBus.ready := True
      //  when (io.hiBus.d2hBus.fire) {
      //    rHiD2hBurstCnt := rHiD2hBurstCnt - 1
      //  }
      //} otherwise {
      //  //myD2hWrBurstStm << io.hiBus.d2hBus
      //  when (io.loBus.d2hBus.fire) {
      //    rState := State.IDLE_OR_NON_BURST
      //  }
      //  io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
      //    dataAssignment=(outp, inp) => {
      //      outp.mainNonBurstInfo := inp.mainNonBurstInfo
      //      outp.burstLast := True
      //      outp.burstFirst := False
      //      outp.burstCnt := 0x0
      //    }
      //  )
      //}
      // END: Old code with less mux-flattening
      //--------
    }
  }
}
//--------
// BEGIN:
// old, known-good design, but not as low latency as well as it should be!
case class LcvBusDebursterSlowStart(
  cfg: LcvBusDebursterConfig
) extends Component {
  //--------
  val io = LcvBusDebursterIo(cfg=cfg)
  def loBusCfg = cfg.loBusCfg
  def hiBusCfg = cfg.hiBusCfg
  io.hiBus.h2dBus.addr.allowOverride
  //--------
  object State
  extends SpinalEnum(defaultEncoding=binaryOneHot) {
    val
      IDLE_OR_NON_BURST,
      START_BURST_WAIT_REMAINING_NON_BURST_D2H_RESPONSES,
      READ_BURST_WAIT_LO_H2D_FIRE,
      READ_BURST_PIPE_1,
      READ_BURST,
      WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE,
      WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE_POST,
      WRITE_BURST_WAIT_FIRST_HI_H2D_FIRE,
      WRITE_BURST
      = newElement();
  }
  val rState = (
    Reg(State())
    init(State.IDLE_OR_NON_BURST)
  )

  def myBurstCntLim = 3//2//3

  val rRdBurstDidFirst = (
    Reg(Bool(), init=False)
  )
  val rRdBurstCnt = (
    Vec.fill(myBurstCntLim)(
      Reg(UInt((loBusCfg.burstCntWidth + 1) bits))
      init(0x0)
    )
  )
  val rWrBurstCnt = (
    Vec.fill(myBurstCntLim)(
      Reg(UInt((loBusCfg.burstCntWidth + 1) bits))
      init(0x0)
    )
  )

  def tempRange = (
    //loBusCfg.burstCntWidth + 1 - 2 downto 0
    rRdBurstCnt(2).high - 1 downto 0
  )

  io.loBus.h2dBus.ready := False
  io.loBus.d2hBus.valid := False
  io.loBus.d2hBus.payload := (
    RegNext(io.loBus.d2hBus.payload, init=io.loBus.d2hBus.payload.getZero)
  )
  io.hiBus.d2hBus.ready := False
  io.hiBus.h2dBus.valid := False
  io.hiBus.h2dBus.payload := (
    RegNext(io.hiBus.h2dBus.payload, init=io.hiBus.h2dBus.payload.getZero)
  )

  def myNonBurstH2dDataAssignmentFunc(
    outp: LcvBusH2dPayload,
    inp: LcvBusH2dPayload,
  ): Unit = {
    outp.mainNonBurstInfo := inp.mainNonBurstInfo
  }
  def myNonBurstD2hDataAssignmentFunc(
    outp: LcvBusD2hPayload,
    inp: LcvBusD2hPayload,
  ): Unit = {
    outp.mainNonBurstInfo := inp.mainNonBurstInfo
    outp.mainBurstInfo := outp.mainBurstInfo.getZero
  }

  val rSavedRdLoH2dPayload = {
    val temp = Reg(LcvBusH2dPayload(cfg=loBusCfg))
    temp.init(temp.getZero)
    temp
  }
  val rSavedWrLoH2dPayload = {
    val temp = Reg(LcvBusH2dPayload(cfg=loBusCfg))
    temp.init(temp.getZero)
    temp
  }

  val rTxnCnt = (
    Reg(UInt(log2Up(cfg.maxNumOutstandingTxns + 1) bits))
    init(0x0)
  )

  def doConnect(
  ): Unit = {
    io.loBus.h2dBus.translateInto(io.hiBus.h2dBus)(
      dataAssignment=myNonBurstH2dDataAssignmentFunc
    )
    io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
      dataAssignment=myNonBurstD2hDataAssignmentFunc
    )

    // at this point, we can just check `io.hiBus.h2dBus.ready` to
    // determine if an h2d bus request is being sent
    // because we know that `io.host.h2dBus.valid === True`
    // from the outer-`switch`.

    // this math here gets rid of the `switch` statement and produces
    // identical results to the `switch` statement.
    // I am not sure this is actually that great of an option but it
    // might be???
    //rTxnCnt := (
    //    rTxnCnt 
    //    + U(
    //      io.hiBus.h2dBus.ready
    //    )
    //    - U(
    //      io.hiBus.d2hBus.fire
    //    )
    //  )

    switch (
      //io.hiBus.h2dBus.ready
      io.hiBus.h2dBus.fire
      ## io.hiBus.d2hBus.fire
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

  switch (rState) {
    is (State.IDLE_OR_NON_BURST) {
      when (
        !io.loBus.h2dBus.valid
        || !io.loBus.h2dBus.burstFirst
      ) {
        doConnect()
      }

      when (
        io.loBus.h2dBus.valid
        && io.loBus.h2dBus.burstFirst
      ) {
        rState := State.START_BURST_WAIT_REMAINING_NON_BURST_D2H_RESPONSES
      }
    }
    is (State.START_BURST_WAIT_REMAINING_NON_BURST_D2H_RESPONSES) {
      switch (
        io.loBus.h2dBus.valid
        ## io.loBus.h2dBus.burstFirst
        ## io.loBus.h2dBus.isWrite
        ## LcvOrR(rTxnCnt)//.orR
      ) {
        //is (M"10-") {
        //  io.hiBus << io.loBus
        //}
        is (M"1100") {
          // io.loBus.h2dBus.valid, burstFirst, !isWrite
          rState := State.READ_BURST_WAIT_LO_H2D_FIRE
        }
        is (M"1110") {
          // io.loBus.h2dBus.valid, burstFirst, isWrite
          rState := State.WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE
        }
        is (M"---1") {
          //io.loBus.d2hBus << io.hiBus.d2hBus

          io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
            dataAssignment=myNonBurstD2hDataAssignmentFunc
          )
        }
        default {
          //io.hiBus << io.loBus
          //doTranslateH2d()
          //doTranslateD2h()
        }
      }
      when (io.loBus.d2hBus.fire) {
        rTxnCnt := rTxnCnt - 1
      }
    }
    is (State.READ_BURST_WAIT_LO_H2D_FIRE) {
      io.loBus.h2dBus.ready := True
      //rSavedRdLoH2dPayload := io.loBus.h2dBus.payload
      when (io.loBus.h2dBus.valid) {
        rState := State.READ_BURST_PIPE_1
      }
    }
    is (State.READ_BURST_PIPE_1) {
      rSavedRdLoH2dPayload := (
        RegNext(
          io.loBus.h2dBus.payload,
          init=io.loBus.h2dBus.payload.getZero
        )
      )
      //rRdBurstCnt.foreach(item => {
      //  item := RegNext(
      //    io.loBus.h2dBus.burstCnt.resize(item.getWidth) - 1,
      //    init=item.getZero
      //  )
      //  //0x0
      //})
      rRdBurstCnt(0) := (
        //RegNext(
        //  io.loBus.h2dBus.burstCnt.resize(rRdBurstCnt(0).getWidth) - 1,
        //  init=rRdBurstCnt(0).getZero
        //)
        //1
        0
      )
      rRdBurstCnt(1) := RegNext(
        io.loBus.h2dBus.burstCnt.resize(rRdBurstCnt(1).getWidth) - 1,
        init=rRdBurstCnt(1).getZero
      )

      //def tempRange = (
      //  rRdBurstCnt(2).high - 1 downto 0
      //)
      rRdBurstCnt(2)(tempRange) := (
        loBusCfg.burstKind match {
          case LcvBusBurstKind.Linear => (
            rRdBurstCnt(2)(tempRange).getZero
          )
          case LcvBusBurstKind.Circular => {
            RegNext(
              io.loBus.h2dBus.addr(
                io.loBus.h2dBus.addr.high downto loBusCfg.burstCntLshift
              ).resize(rRdBurstCnt(2)(tempRange).getWidth),
              init=rRdBurstCnt(2)(tempRange).getZero
            )
          }
          case _ => {
            require(false)
            rRdBurstCnt(2)(tempRange).getZero
          }
        }
      )

      //rRdBurstCnt(2) := 0
      rRdBurstDidFirst := False

      rState := State.READ_BURST
    }
    is (State.READ_BURST) {
      def rHiH2dBurstCnt = rRdBurstCnt(0)
      def rHiD2hBurstCnt = rRdBurstCnt(1)
      //def rHiD2hRevBurstCnt = rRdBurstCnt(2)

      //def tempRange = (
      //  rRdBurstCnt(2).high - 1 downto 0
      //)

      //--------
      // BEGIN: H2D
      when (!rHiH2dBurstCnt.msb) {
        //when (io.hiBus.h2dBus.fire) {
        //  rHiH2dBurstCnt := rHiH2dBurstCnt + 1
        //  rRdBurstCnt(2)(tempRange) := rRdBurstCnt(2)(tempRange) + 1
        //}
        io.hiBus.h2dBus.valid := True
        io.hiBus.h2dBus.mainNonBurstInfo := (
          rSavedRdLoH2dPayload.mainNonBurstInfo
        )
        io.hiBus.h2dBus.addr := rSavedRdLoH2dPayload.burstAddr(
          //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0),
          //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0),
          rRdBurstCnt(2)(tempRange),
          incrBurstCnt=false,
        )
        //io.loBus.h2dBus.translateInto(io.hiBus.h2dBus)(
        //  dataAssignment=(outp, inp) => {
        //    outp.mainNonBurstInfo := inp.mainNonBurstInfo
        //  }
        //)
      }

      when (
        !rHiH2dBurstCnt.msb
        && io.hiBus.h2dBus.fire
      ) {
        rHiH2dBurstCnt := rHiH2dBurstCnt + 1
        rRdBurstCnt(2)(tempRange) := rRdBurstCnt(2)(tempRange) + 1
      }
      // END: H2D
      //--------

      // BEGIN: D2H
      when (!rHiD2hBurstCnt.msb) {
        //when (io.hiBus.d2hBus.fire) {
        //  rHiD2hBurstCnt := rHiD2hBurstCnt - 1
        //  rRdBurstDidFirst := True
        //}
        io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
          dataAssignment=(outp, inp) => {
            outp.mainNonBurstInfo := inp.mainNonBurstInfo

            //rRdBurstDidFirst := True
            outp.burstLast := False
            outp.burstFirst := !rRdBurstDidFirst
            outp.burstCnt := 0x0
          }
        )
      } otherwise {
        //when (io.loBus.d2hBus.fire) {
        //  rState := State.IDLE_OR_NON_BURST
        //}
        io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
          dataAssignment=(outp, inp) => {
            outp.mainNonBurstInfo := inp.mainNonBurstInfo
            outp.burstLast := True
            outp.burstFirst := False
            outp.burstCnt := 0x0
          }
        )
      }

      when (
        !rHiD2hBurstCnt.msb
        && io.hiBus.d2hBus.fire
      ) {
        rHiD2hBurstCnt := rHiD2hBurstCnt - 1
        rRdBurstDidFirst := True
      }

      when (
        rHiD2hBurstCnt.msb
        && io.loBus.d2hBus.fire
      ) {
        rState := State.IDLE_OR_NON_BURST
      }
      // END: D2H
      //--------
      // BEGIN: Old code with less mux-flattening
      //when (!rHiH2dBurstCnt.msb) {
      //  when (io.hiBus.h2dBus.fire) {
      //    rHiH2dBurstCnt := rHiH2dBurstCnt + 1
      //    rRdBurstCnt(2)(tempRange) := rRdBurstCnt(2)(tempRange) + 1
      //  }
      //  io.hiBus.h2dBus.valid := True
      //  io.hiBus.h2dBus.mainNonBurstInfo := (
      //    rSavedRdLoH2dPayload.mainNonBurstInfo
      //  )
      //  io.hiBus.h2dBus.addr := rSavedRdLoH2dPayload.burstAddr(
      //    //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0),
      //    //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0),
      //    rRdBurstCnt(2)(tempRange),
      //    incrBurstCnt=false,
      //  )
      //  //io.loBus.h2dBus.translateInto(io.hiBus.h2dBus)(
      //  //  dataAssignment=(outp, inp) => {
      //  //    outp.mainNonBurstInfo := inp.mainNonBurstInfo
      //  //  }
      //  //)
      //}

      //when (!rHiD2hBurstCnt.msb) {
      //  //io.hiBus.d2hBus.ready := True
      //  when (io.hiBus.d2hBus.fire) {
      //    rHiD2hBurstCnt := rHiD2hBurstCnt - 1
      //    rRdBurstDidFirst := True
      //  }
      //  io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
      //    dataAssignment=(outp, inp) => {
      //      outp.mainNonBurstInfo := inp.mainNonBurstInfo

      //      //rRdBurstDidFirst := True
      //      outp.burstLast := False
      //      outp.burstFirst := !rRdBurstDidFirst
      //      outp.burstCnt := 0x0
      //    }
      //  )
      //} otherwise {
      //  //myD2hWrBurstStm << io.hiBus.d2hBus
      //  when (io.loBus.d2hBus.fire) {
      //    rState := State.IDLE_OR_NON_BURST
      //  }
      //  io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
      //    dataAssignment=(outp, inp) => {
      //      outp.mainNonBurstInfo := inp.mainNonBurstInfo
      //      outp.burstLast := True
      //      outp.burstFirst := False
      //      outp.burstCnt := 0x0
      //    }
      //  )
      //}
      // END: Old code with less mux-flattening
      //--------
    }
    is (State.WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE) {
      io.loBus.h2dBus.ready := True
      when (io.loBus.h2dBus.valid) {
        rState := State.WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE_POST
      }
    }
    is (State.WRITE_BURST_WAIT_FIRST_LO_H2D_FIRE_POST) {
      rSavedWrLoH2dPayload := (
        RegNext(
          io.loBus.h2dBus.payload,
          init=io.loBus.h2dBus.payload.getZero
        )
      )
      //rWrBurstCnt.foreach(item => {
      //  item := RegNext(
      //    io.loBus.h2dBus.burstCnt.resize(item.getWidth) - 1,
      //    init=item.getZero
      //  )
      //  //0x0
      //})
      rWrBurstCnt(0) := (
        //RegNext(
        //  io.loBus.h2dBus.burstCnt.resize(rWrBurstCnt(0).getWidth) - 1,
        //  init=rWrBurstCnt(0).getZero
        //)
        1
        //2
      )
      rWrBurstCnt(1) := RegNext(
        io.loBus.h2dBus.burstCnt.resize(rWrBurstCnt(1).getWidth) - 1,
        init=rWrBurstCnt(1).getZero
      )
      rWrBurstCnt(2)(tempRange) := (
        loBusCfg.burstKind match {
          case LcvBusBurstKind.Linear => (
            //rWrBurstCnt(2)(tempRange).getZero
            U(s"${rWrBurstCnt(2)(tempRange).getWidth}'d1")
          )
          case LcvBusBurstKind.Circular => {
            RegNext(
              io.loBus.h2dBus.addr(
                io.loBus.h2dBus.addr.high downto loBusCfg.burstCntLshift
              ).resize(rWrBurstCnt(2)(tempRange).getWidth),
              init=rWrBurstCnt(2)(tempRange).getZero
            )
          }
          case _ => {
            require(false)
            rWrBurstCnt(2)(tempRange).getZero
          }
        }
      )
      //rWrBurstCnt(2) := 0
      rState := State.WRITE_BURST_WAIT_FIRST_HI_H2D_FIRE
    }
    is (State.WRITE_BURST_WAIT_FIRST_HI_H2D_FIRE) {
      io.hiBus.h2dBus.valid := True
      io.hiBus.h2dBus.mainNonBurstInfo := (
        rSavedWrLoH2dPayload.mainNonBurstInfo 
      )
      def rHiH2dBurstCnt = rWrBurstCnt(0)
      io.hiBus.h2dBus.addr := rSavedWrLoH2dPayload.burstAddr(
        //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0).getZero,
        rWrBurstCnt(2)(tempRange),
        incrBurstCnt=false,
      )
      when (io.hiBus.h2dBus.ready) {
        rState := State.WRITE_BURST
      }
    }
    is (State.WRITE_BURST) {
      def rHiH2dBurstCnt = rWrBurstCnt(0)
      def rHiD2hBurstCnt = rWrBurstCnt(1)
      //def rHiD2hRevBurstCnt = rWrBurstCnt(2)

      when (
        !rHiH2dBurstCnt.msb
        && io.hiBus.h2dBus.fire
      ) {
        rHiH2dBurstCnt := rHiH2dBurstCnt + 1
        rWrBurstCnt(2)(tempRange) := rWrBurstCnt(2)(tempRange) + 1
      }

      when (
        !rHiH2dBurstCnt.msb
      ) {
        io.loBus.h2dBus.translateInto(io.hiBus.h2dBus)(
          dataAssignment=(outp, inp) => {
            outp.mainNonBurstInfo := inp.mainNonBurstInfo
            outp.addr := rSavedWrLoH2dPayload.burstAddr(
              //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0),
              rWrBurstCnt(2)(tempRange),
              incrBurstCnt=false,
            )
          }
        )
      }

      when (!rHiD2hBurstCnt.msb) {
        io.hiBus.d2hBus.ready := True
        //when (io.hiBus.d2hBus.fire) {
        //  rHiD2hBurstCnt := rHiD2hBurstCnt - 1
        //}
      } otherwise {
        ////myD2hWrBurstStm << io.hiBus.d2hBus
        //when (io.loBus.d2hBus.fire) {
        //  rState := State.IDLE_OR_NON_BURST
        //}
        io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
          dataAssignment=(outp, inp) => {
            outp.mainNonBurstInfo := inp.mainNonBurstInfo
            outp.burstLast := True
            outp.burstFirst := False
            outp.burstCnt := 0x0
          }
        )
      }

      when (
        !rHiD2hBurstCnt.msb
        && io.hiBus.d2hBus.fire
      ) {
        rHiD2hBurstCnt := rHiD2hBurstCnt - 1
      }

      when (
        rHiD2hBurstCnt.msb
        && io.loBus.d2hBus.fire
      ) {
        rState := State.IDLE_OR_NON_BURST
      }
      //--------
      // BEGIN: Old code with less mux-flattening
      //when (!rHiH2dBurstCnt.msb) {
      //  when (io.hiBus.h2dBus.fire) {
      //    rHiH2dBurstCnt := rHiH2dBurstCnt + 1
      //    rWrBurstCnt(2)(tempRange) := rWrBurstCnt(2)(tempRange) + 1
      //  }
      //  io.loBus.h2dBus.translateInto(io.hiBus.h2dBus)(
      //    dataAssignment=(outp, inp) => {
      //      outp.mainNonBurstInfo := inp.mainNonBurstInfo
      //      outp.addr := rSavedWrLoH2dPayload.burstAddr(
      //        //rHiH2dBurstCnt(rHiH2dBurstCnt.high - 1 downto 0),
      //        rWrBurstCnt(2)(tempRange),
      //        incrBurstCnt=false,
      //      )
      //    }
      //  )
      //}

      //when (!rHiD2hBurstCnt.msb) {
      //  io.hiBus.d2hBus.ready := True
      //  when (io.hiBus.d2hBus.fire) {
      //    rHiD2hBurstCnt := rHiD2hBurstCnt - 1
      //  }
      //} otherwise {
      //  //myD2hWrBurstStm << io.hiBus.d2hBus
      //  when (io.loBus.d2hBus.fire) {
      //    rState := State.IDLE_OR_NON_BURST
      //  }
      //  io.hiBus.d2hBus.translateInto(io.loBus.d2hBus)(
      //    dataAssignment=(outp, inp) => {
      //      outp.mainNonBurstInfo := inp.mainNonBurstInfo
      //      outp.burstLast := True
      //      outp.burstFirst := False
      //      outp.burstCnt := 0x0
      //    }
      //  )
      //}
      // END: Old code with less mux-flattening
      //--------
    }
  }
}
// END:
// old, known-good design, but not as low latency as well as it should be!
//--------
//--------

//case class LcvBusBurstAdapterConfig(
//  hostBusCfg: LcvBusConfig,
//  devBusCfg: LcvBusConfig,
//) {
//  hostBusCfg.needSameDataWidth(that=devBusCfg)
//  hostBusCfg.needSameAddrWidth(that=devBusCfg)
//  hostBusCfg.needSameSrcWidth(that=devBusCfg)
//  require(
//    hostBusCfg.burstCntWidth >= devBusCfg.burstCntWidth,
//    s"Required: hostBusCfg.burstCntWidth (${hostBusCfg.burstCntWidth}) "
//    + s">= devBusCfg.burstCntWidth (${devBusCfg.burstCntWidth})"
//  )
//  require(
//    hostBusCfg.burstCntWidth > 0,
//    s"Required: hostBusCfg.burstCntWidth (${hostBusCfg.burstCntWidth}) > 0"
//  )
//  //require(
//  //  devBusCfg.burstCntWidth == 0
//  //)
//}
//
//case class LcvBusBurstAdapterIo(
//  cfg: LcvBusBurstAdapterConfig
//) extends Bundle {
//  //--------
//  val hostBus = slave(LcvBusIo(cfg=cfg.hostBusCfg))
//  val devBus = master(LcvBusIo(cfg=cfg.devBusCfg))
//  //--------
//  //val hostH2dBus = (
//  //  slave(new Stream(
//  //    sendPayloadType=Some(LcvBusH2dPayload(cfg=cfg.hostBusCfg)),
//  //    recvPayloadType=None,
//  //  ))
//  //)
//  //val hostD2hBus = (
//  //  master(new Stream(
//  //    sendPayloadType=Some(LcvBusD2hPayload(cfg=cfg.hostBusCfg)),
//  //    recvPayloadType=None,
//  //  ))
//  //)
//
//  //val devH2dBus = (
//  //  master(new Stream(
//  //    sendPayloadType=Some(LcvBusH2dPayload(cfg=cfg.devBusCfg)),
//  //    recvPayloadType=None,
//  //  ))
//  //)
//  //val devD2hBus = (
//  //  slave(new Stream(
//  //    sendPayloadType=Some(LcvBusD2hPayload(cfg=cfg.devBusCfg)),
//  //    recvPayloadType=None,
//  //  ))
//  //)
//}
//
//case class LcvBusBurstAdapter(
//  cfg: LcvBusBurstAdapterConfig
//) extends Component {
//  //--------
//  val io = LcvBusBurstAdapterIo(cfg=cfg)
//  //--------
//  //io.hostBus.h2dBus
//  //--------
//
//  io.devBus.h2dBus.valid := (
//    //io.hostBus.h2dBus.valid
//    RegNext(
//      next=io.devBus.h2dBus.valid,
//      init=io.devBus.h2dBus.valid.getZero,
//    )
//  )
//  io.hostBus.h2dBus.ready := (
//    //io.devBus.h2dBus.ready
//    RegNext(
//      next=io.hostBus.h2dBus.ready,
//      init=io.hostBus.h2dBus.ready.getZero,
//    )
//  )
//  io.devBus.h2dBus.payload := (
//    //io.hostBus.h2dBus.payload.mainNonBurstInfo
//    RegNext(
//      next=io.devBus.h2dBus.payload,
//      init=io.devBus.h2dBus.payload.getZero,
//    )
//  )
//  //--------
//  io.hostBus.d2hBus.valid := (
//    //io.devBus.d2hBus.valid
//    RegNext(
//      next=io.hostBus.d2hBus.valid,
//      init=io.hostBus.d2hBus.valid.getZero,
//    )
//  )
//  io.devBus.d2hBus.ready := (
//    //io.hostBus.d2hBus.ready
//    RegNext(
//      next=io.devBus.d2hBus.ready,
//      init=io.devBus.d2hBus.ready.getZero,
//    )
//  )
//  io.hostBus.d2hBus.payload := (
//    //io.devBus.d2hBus.payload.mainNonBurstInfo
//    RegNext(
//      next=io.hostBus.d2hBus.payload,
//      init=io.hostBus.d2hBus.payload.getZero,
//    )
//  )
//  //--------
//  //def myHostH2dNextValid = io.hostBus.h2dBus.valid
//  //def myHostH2dReady = io.hostBus.h2dBus.ready
//  def myHostH2dNonBurstInfo = io.hostBus.h2dBus.payload.mainNonBurstInfo
//  def myHostH2dBurstInfo = io.hostBus.h2dBus.payload.mainBurstInfo
//
//  //def myHostD2hNextValid = io.hostBus.d2hBus.valid
//  //def myHostD2hReady = io.hostBus.d2hBus.ready
//  def myHostD2hNonBurstInfo = io.hostBus.d2hBus.payload.mainNonBurstInfo
//  def myHostD2hBurstInfo = io.hostBus.d2hBus.payload.mainBurstInfo
//  //--------
//  //def myDevH2dNextValid = io.devBus.h2dBus.valid
//  //def myDevH2dReady = io.devBus.h2dBus.ready
//  def myDevH2dNonBurstInfo = io.devBus.h2dBus.payload.mainNonBurstInfo
//  def myDevH2dBurstInfo = io.devBus.h2dBus.payload.mainBurstInfo
//
//  //def myDevD2hNextValid = io.devBus.d2hBus.valid
//  //def myDevD2hReady = io.devBus.d2hBus.ready
//  def myDevD2hNonBurstInfo = io.devBus.d2hBus.payload.mainNonBurstInfo
//  def myDevD2hBurstInfo = io.devBus.d2hBus.payload.mainBurstInfo
//  //--------
//  object DevBurstlessState
//  extends SpinalEnum(defaultEncoding=binarySequential) {
//    val
//      IDLE,
//      NON_BURST,
//      READ_BURST,
//      WRITE_BURST
//      = newElement();
//  }
//  val myDevBurstlessArea = (
//    cfg.devBusCfg.burstCntWidth == 0
//  ) generate (
//  new Area {
//    io.devBus.h2dBus.payload.mainNonBurstInfo.addr.allowOverride
//    val rSavedH2dSendData = {
//      val temp = (
//        //Reg(Flow(LcvBusH2dPayloadMainBurstInfo(cfg=cfg.hostBusCfg)))
//        Reg(LcvBusH2dPayload(cfg=cfg.hostBusCfg))
//      )
//      temp.init(temp.getZero)
//      temp
//    }
//    //val rDevBurstInfo = {
//    //  val temp = (
//    //    //Reg(Flow(LcvBusD2hPayloadMainBurstInfo(cfg=cfg.hostBusCfg)))
//    //    Reg(LcvBusD2hPayload(cfg=cfg.hostBusCfg))
//    //  )
//    //  temp.init(temp.getZero)
//    //  temp
//    //}
//    //--------
//    val rPrevHostD2hBurstInfo = (
//      RegNext(
//        next=myHostD2hBurstInfo,
//        init=myHostD2hBurstInfo.getZero,
//      )
//    )
//    val rSavedBurstCntForH2d = (
//      Reg(
//        //cloneOf(myHostD2hBurstInfo.burstCnt)
//        UInt((myHostD2hBurstInfo.burstCnt.getWidth + 1) bits)
//      )
//      init(0x0)
//    )
//    val rSavedBurstCntForD2h = (
//      Reg(
//        //cloneOf(myHostD2hBurstInfo.burstCnt)
//        UInt((myHostD2hBurstInfo.burstCnt.getWidth + 1) bits)
//      )
//      init(0x0)
//    )
//    val rMyH2dCnt = (
//      Reg(
//        //cloneOf(myHostD2hBurstInfo.burstCnt)
//        UInt((myHostD2hBurstInfo.burstCnt.getWidth + 1) bits)
//      )
//      init(0x0)
//    )
//    val rMyD2hCnt = (
//      Reg(
//        //cloneOf(myHostD2hBurstInfo.burstCnt)
//        UInt((myHostD2hBurstInfo.burstCnt.getWidth + 1) bits)
//      )
//      init(0x0)
//    )
//
//    //myHostD2hBurstInfo := rPrevHostD2hBurstInfo
//    //--------
//    val myHadH2dFire = (
//      Bool()
//    )
//    myHadH2dFire := False
//
//    val rSavedHadH2dFire = (
//      Reg(Bool(), init=False)
//    )
//    when (myHadH2dFire) {
//      rSavedHadH2dFire := True
//    }
//
//    val stickyHadH2dFire = (
//      myHadH2dFire
//      || rSavedHadH2dFire
//    )
//    //--------
//    val myHadD2hFire = (
//      Bool()
//    )
//    myHadD2hFire := False
//
//    val rSavedHadD2hFire = (
//      Reg(Bool(), init=False)
//    )
//    when (myHadD2hFire) {
//      rSavedHadD2hFire := True
//    }
//
//    val stickyHadD2hFire = (
//      myHadD2hFire
//      || rSavedHadD2hFire
//    )
//    //--------
//    val rState = (
//      Reg(DevBurstlessState())
//      init(DevBurstlessState.IDLE)
//    )
//    switch (rState) {
//      is (DevBurstlessState.IDLE) {
//        myHostD2hBurstInfo := (
//          myHostD2hBurstInfo.getZero
//        )
//
//        io.devBus.h2dBus.valid := io.hostBus.h2dBus.valid
//        io.hostBus.h2dBus.ready := False
//
//        io.hostBus.d2hBus.valid := False
//        io.devBus.d2hBus.ready := False
//
//        //io.hostBus.d2hBus.payload.mainBurstInfo := (
//        //  io.hostBus.d2hBus.payload.mainBurstInfo.getZero
//        //)
//
//        rSavedHadH2dFire := False
//        rSavedHadD2hFire := False
//        rSavedBurstCntForH2d := (
//          myHostH2dBurstInfo.burstCnt.resize(rSavedBurstCntForH2d.getWidth)
//        )
//        rSavedBurstCntForD2h := (
//          myHostH2dBurstInfo.burstCnt.resize(rSavedBurstCntForD2h.getWidth)
//        )
//        rMyH2dCnt := (
//          //myHostH2dBurstInfo.burstCnt
//          0x0
//        )
//        rMyD2hCnt := (
//          //myHostH2dBurstInfo.burstCnt
//          0x0
//        )
//        rSavedH2dSendData := io.hostBus.h2dBus.payload
//
//        io.devBus.h2dBus.payload.addr := (
//          //io.devBus.h2dBus.payload.burstAddr(someBurstCnt=rMyH2dCnt)
//          rSavedH2dSendData.burstAddr(someBurstCnt=rMyH2dCnt.getZero)
//        )
//
//        switch (
//          io.hostBus.h2dBus.valid
//          ## myHostH2dNonBurstInfo.isWrite
//          ## myHostH2dBurstInfo.burstFirst
//        ) {
//          is (M"1-0") {
//            // !burstFirst
//            rState := DevBurstlessState.NON_BURST
//
//            //io.devBus.h2dBus.valid := io.hostBus.h2dBus.valid
//            //io.hostBus.h2dBus.ready := io.devBus.h2dBus.ready
//
//            //io.hostBus.d2hBus.valid := io.devBus.d2hBus.valid
//            //io.devBus.d2hBus.ready := io.hostBus.d2hBus.ready
//
//            //rMyCnt := 1
//            rSavedHadH2dFire := False
//            rSavedHadD2hFire := False
//          }
//          is (B"101") {
//            // !isWrite, burstFirst
//            rState := DevBurstlessState.READ_BURST
//
//            myHostD2hBurstInfo.burstCnt := (
//              myHostH2dBurstInfo.burstCnt
//            )
//          }
//          is (B"111") {
//            // isWrite, burstFirst
//            rState := DevBurstlessState.WRITE_BURST
//
//            myHostD2hBurstInfo.burstCnt := (
//              myHostH2dBurstInfo.burstCnt
//            )
//          }
//          default {
//            // anything else
//          }
//        }
//      }
//      is (DevBurstlessState.NON_BURST) {
//        io.devBus.h2dBus.valid := io.hostBus.h2dBus.valid
//        io.devBus.h2dBus.payload := io.hostBus.h2dBus.payload
//        io.hostBus.h2dBus.ready := io.devBus.h2dBus.ready
//
//        io.hostBus.d2hBus.valid := io.devBus.d2hBus.valid
//        io.hostBus.d2hBus.payload.mainNonBurstInfo := (
//          io.devBus.d2hBus.payload.mainNonBurstInfo
//        )
//        io.devBus.d2hBus.ready := io.hostBus.d2hBus.ready
//
//        when (
//          RegNext(
//            next=io.hostBus.h2dBus.valid,
//            init=False,
//          )
//          && io.hostBus.h2dBus.ready
//        ) {
//          myHadH2dFire := True
//        }
//
//        when (
//          RegNext(
//            next=io.devBus.d2hBus.valid,
//            init=False,
//          )
//          && io.devBus.d2hBus.ready
//        ) {
//          myHadD2hFire := True
//        }
//
//        when (stickyHadH2dFire && stickyHadD2hFire) {
//          rState := DevBurstlessState.IDLE
//        }
//      }
//      is (DevBurstlessState.READ_BURST) {
//        io.hostBus.h2dBus.ready := False
//
//        io.devBus.h2dBus.payload := io.hostBus.h2dBus.payload
//
//        io.hostBus.d2hBus.valid := io.devBus.d2hBus.valid
//        io.hostBus.d2hBus.payload.mainNonBurstInfo := (
//          io.devBus.d2hBus.payload.mainNonBurstInfo
//        )
//        io.devBus.d2hBus.ready := io.hostBus.d2hBus.ready
//
//        io.devBus.h2dBus.valid := True
//        io.devBus.h2dBus.payload.addr := (
//          //io.devBus.h2dBus.payload.burstAddr(someBurstCnt=rMyH2dCnt)
//          rSavedH2dSendData.burstAddr(someBurstCnt=rMyH2dCnt)
//        )
//        when (
//          RegNext(
//            next=io.devBus.h2dBus.valid,
//            init=False,
//          )
//          && io.devBus.h2dBus.ready
//        ) {
//          when (rMyH2dCnt < rSavedBurstCntForH2d) {
//            rMyH2dCnt := rMyH2dCnt + 1
//          } otherwise {
//            myHadH2dFire := True
//          }
//        }
//
//        when (rose(
//          RegNext(
//            next=stickyHadH2dFire,
//            init=False,
//          )
//        )) {
//          io.hostBus.h2dBus.ready := True
//        }
//
//        when (stickyHadH2dFire) {
//          io.devBus.h2dBus.valid := False
//        }
//
//        when (
//          RegNext(
//            next=io.devBus.d2hBus.valid,
//            init=False,
//          )
//          && io.devBus.d2hBus.ready
//        ) {
//          when (rMyD2hCnt < rSavedBurstCntForD2h) {
//            rMyD2hCnt := rMyD2hCnt + 1
//          } otherwise {
//            myHadD2hFire := True
//          }
//        }
//        when (
//          RegNext(
//            next=io.hostBus.d2hBus.payload.mainBurstInfo.burstFirst,
//            init=False
//          )
//        ) {
//          io.hostBus.d2hBus.payload.mainBurstInfo.burstFirst := False
//        }
//        when (rMyD2hCnt >= rSavedBurstCntForD2h) {
//          io.hostBus.d2hBus.payload.mainBurstInfo.burstLast := True
//        }
//
//        when (stickyHadH2dFire && stickyHadD2hFire) {
//          rState := DevBurstlessState.IDLE
//        }
//
//        //when (
//        //  RegNext(
//        //    next=io.devBus.d2hBus.valid,
//        //    init=False,
//        //  )
//        //) {
//        //  myHostD2hBurstInfo.burstFirst := (
//        //    myHostD2hBurstInfo.burstCnt === rSavedBurstCnt
//        //  )
//        //  myHostD2hBurstInfo.burstLast := (
//        //    myHostD2hBurstInfo.burstCnt === 0x0
//        //  )
//        //  when (io.devBus.d2hBus.ready) {
//        //    when (myHostD2hBurstInfo.burstLast) {
//        //      rState := DevBurstlessState.IDLE
//        //    } otherwise {
//        //      myHostD2hBurstInfo.burstCnt := (
//        //        rPrevHostD2hBurstInfo.burstCnt - 1
//        //      )
//        //    }
//        //  }
//        //}
//      }
//      is (DevBurstlessState.WRITE_BURST) {
//      }
//    }
//  })
//}
