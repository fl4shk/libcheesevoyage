package libcheesevoyage.bus.lcvBus

import spinal.core._
import spinal.core.formal._
import spinal.core.sim._
import spinal.lib._
import spinal.lib.misc.pipeline._


case class CalcLcvBusShiftedDataEtcIo(
  busCfg: LcvBusConfig,
  isWrite: Boolean,
) extends Bundle {
  //--------
  require(!busCfg.haveByteEn)
  //--------
  //val h2dPayload = in(LcvBusH2dPayload(cfg=busCfg))
  //val addr = in(UInt(busCfg.addrWidth bits))
  val addrLo = in(UInt(busCfg.addrLoWidth bits))
  val data = in(UInt(busCfg.dataWidth bits))
  val byteSize = in(UInt(busCfg.byteSizeWidth bits))

  val byteEn = (
    isWrite
  ) generate (
    out(UInt(busCfg.byteEnWidth bits))
  )
  val shiftedData = out(UInt(busCfg.dataWidth bits))
  //--------
}

case class CalcLcvBusShiftedDataEtc(
  busCfg: LcvBusConfig,
  isWrite: Boolean,
) extends Component {
  val io = CalcLcvBusShiftedDataEtcIo(
    busCfg=busCfg,
    isWrite=isWrite
  )
  //io.byteEn := U(io.byteEn.getWidth bits, default -> True)
  //io.shiftedData := io.data
  val myWriteArea = (
    isWrite
  ) generate (new Area {
    switch (
      //io.haveFullWord
      //## 
      io.byteSize
      //## io.addr(busCfg.byteSizeWidth - 1 downto 0)
      ## io.addrLo
    ) {
      for (
        //idx <- 0 until (1 << (busCfg.byteSizeWidth * 2))
        idx <- 0 until (1 << (busCfg.byteSizeWidth + busCfg.addrLoWidth))
      ) {
        val myAddrLo = (
          //idx & ((1 << busCfg.byteSizeWidth) - 1)
          idx & ((1 << busCfg.addrLoWidth) - 1)
        )
        // myAddrLo represents the low bits of the address 
        val myByteSize = (
          (
            idx
            & (
              ((1 << busCfg.byteSizeWidth) - 1)
              << busCfg.addrLoWidth//busCfg.byteSizeWidth
            )
          ) >> busCfg.addrLoWidth//busCfg.byteSizeWidth
        )
        // myByteSize represents the value of `byteSize + 1`
        val tempByteSizeMask = (
          //(1 << (myByteSize + 1)) - 1
          ((1 << (myByteSize + 3)) / 8).toInt
        )
        val myByteSizeMask = (
          tempByteSizeMask | ((1 << tempByteSizeMask) - 1)
        )
        val myByteSizeShiftedMask = (
          myByteSizeMask << myAddrLo
        )
        //println(
        //  s"idx:${idx} myByteSize:${myByteSize} myAddrLo:${myAddrLo} "
        //  + s"myByteSizeMask:${myByteSizeMask} "
        //  + s"myByteSizeShiftedMask:${myByteSizeShiftedMask}"
        //)
        is (idx) {
          io.byteEn := (
            U(s"32'd${myByteSizeShiftedMask}")
            .resize(io.byteEn.getWidth)
          )
        }
      }
      //println(" ")
      //default {
      //  //io.byteEn := 0x0
      //  io.byteEn := U(io.byteEn.getWidth bits, default -> True)
      //  //io.shiftedData := io.data
      //}
    }
    switch (
      //io.haveFullWord
      //## 
      //io.addr(busCfg.byteSizeWidth - 1 downto 0)
      io.addrLo
    ) {
      for (
        //idx <- 0 until (1 << busCfg.byteSizeWidth)
        idx <- 0 until (1 << busCfg.addrLoWidth)
      ) {
        val myAddrLo = (
          //idx & ((1 << busCfg.byteSizeWidth) - 1)
          idx & ((1 << busCfg.addrLoWidth) - 1)
        )
        // myAddrLo represents the low bits of the address 
        is (idx) {
          io.shiftedData := Cat(
            io.data,
            U(s"${8 * idx}'d0")
          ).asUInt.resize(io.shiftedData.getWidth)
        }
      }
      //default {
      //  io.shiftedData := io.data
      //}
    }
  })
  val myReadArea = (
    !isWrite
  ) generate (new Area {
    switch (
      io.byteSize
      ## io.addrLo
    ) {
      for (
        //idx <- 0 until (1 << (busCfg.byteSizeWidth * 2))
        idx <- 0 until (1 << (busCfg.byteSizeWidth + busCfg.addrLoWidth))
      ) {
        val myAddrLo = (
          //idx & ((1 << busCfg.byteSizeWidth) - 1)
          //idx & ((1 << busCfg.byteSizeWidth) - 1)
          idx & ((1 << busCfg.addrLoWidth) - 1)
        )
        // myAddrLo represents the low bits of the address 

        val myByteSize = (
          (
            idx
            & (
              ((1 << busCfg.byteSizeWidth) - 1)
              << busCfg.addrLoWidth//busCfg.byteSizeWidth
            )
          ) >> busCfg.addrLoWidth//busCfg.byteSizeWidth
        )
        // myByteSize represents the value of `num bytes + 1`

        val myBitSize = 1 << (myByteSize + 3)

        //val myAddrShift = log2Up(myByteSize + 1)
        val myDataShift = (
          (myAddrLo & (~((1 << myByteSize) - 1))) << 3
        )
        //println(
        //  s"idx:${idx} myByteSize:${myByteSize} myAddrLo:${myAddrLo} "
        //  + s"myBitSize:${myBitSize} "
        //  + s"myDataShift:${myDataShift} "
        //)

        is (idx) {
          io.shiftedData := (
            io.data(
              io.data.high downto myDataShift
            )(
              (myBitSize.min(busCfg.dataWidth)) - 1 downto 0
            ).resize(io.shiftedData.getWidth)
          )
        }
      }
      //println(" ")
    }
  })
}

case class LcvBusH2dShiftedDataEtcStreamAdapterConfig(
  loBusCfg: LcvBusConfig,
) {
  //--------
  require(!loBusCfg.haveByteEn)
  //--------
  val hiBusCfg = LcvBusConfig(
    mainCfg=loBusCfg.mainCfg.mkCopyWithByteEn(Some(true)),
    cacheCfg=loBusCfg.cacheCfg
  )
  //--------
}

case class LcvBusH2dShiftedDataEtcStreamAdapterIo(
  cfg: LcvBusH2dShiftedDataEtcStreamAdapterConfig
) extends Bundle {
  val loH2dBus = slave(Stream(LcvBusH2dPayload(cfg=cfg.loBusCfg)))
  val hiH2dBus = master(Stream(LcvBusH2dPayload(cfg=cfg.hiBusCfg)))
}

case class LcvBusH2dShiftedDataEtcStreamAdapter(
  cfg: LcvBusH2dShiftedDataEtcStreamAdapterConfig
) extends Component {
  //--------
  val io = LcvBusH2dShiftedDataEtcStreamAdapterIo(cfg=cfg)
  //--------
  val myCalc = CalcLcvBusShiftedDataEtc(
    busCfg=cfg.loBusCfg,
    isWrite=true,
  )
  //--------
  io.loH2dBus.translateInto(io.hiH2dBus)(
    dataAssignment=(outp, inp) => {
      //myCalc.io.h2dPayload := inp
      myCalc.io.addrLo := inp.addr(
        //cfg.loBusCfg.byteSizeWidth - 1 downto 0
        cfg.loBusCfg.addrLoWidth - 1 downto 0
      )
      myCalc.io.data := inp.data
      myCalc.io.byteSize := inp.byteSize
      //outp := inp
      outp.mainNonBurstInfo.infoShared := inp.mainNonBurstInfo.infoShared
      outp.mainNonBurstInfo.infoByteSizeEtc := (
        inp.mainNonBurstInfo.infoByteSizeEtc
      )

      //outp.byteEn.allowOverride
      outp.data.allowOverride
      outp.byteEn := myCalc.io.byteEn
      outp.data := myCalc.io.shiftedData
      
      if (outp.mainBurstInfo != null) {
        outp.mainBurstInfo := inp.mainBurstInfo
      }
      //if (outp.cacheInfo != null) {
      //  outp.cacheInfo := inp.cacheInfo
      //}
      if (outp.txnCnt != null) {
        outp.txnCnt := inp.txnCnt
      }
    }
  )
}

case class LcvBusD2hShiftedDataEtcStreamAdapterConfig(
  busCfg: LcvBusConfig,
) {
  //--------
  require(!busCfg.haveByteEn)
  //--------
}

case class LcvBusD2hShiftedDataEtcStreamAdapterIo(
  cfg: LcvBusD2hShiftedDataEtcStreamAdapterConfig
) extends Bundle {
  //val addrLo = in(UInt(cfg.busCfg.byteSizeWidth bits))
  //val addr = in(UInt(cfg.busCfg.addrWidth bits))
  //val byteSize = in(UInt(cfg.busCfg.byteSizeWidth bits))
  val loD2hBus = slave(Stream(LcvBusD2hPayload(
    cfg=cfg.busCfg,
    includeByteSizeEtc=true,
  )))
  val hiD2hBus = master(Stream(LcvBusD2hPayload(cfg=cfg.busCfg)))
}

case class LcvBusD2hShiftedDataEtcStreamAdapter(
  cfg: LcvBusD2hShiftedDataEtcStreamAdapterConfig
) extends Component {
  //--------
  val io = LcvBusD2hShiftedDataEtcStreamAdapterIo(cfg=cfg)
  //--------
  val myCalc = CalcLcvBusShiftedDataEtc(
    busCfg=cfg.busCfg,
    isWrite=false,
  )
  //--------
  io.loD2hBus.translateInto(io.hiD2hBus)(
    dataAssignment=(outp, inp) => {
      //myCalc.io.h2dPayload := inp
      //myCalc.io.addrLo := io.addr(
      //  //inp.addr
      //  cfg.busCfg.byteSizeWidth - 1 downto 0
      //)
      myCalc.io.data := inp.data
      myCalc.io.byteSize := inp.byteSize //inp.byteSize
      myCalc.io.addrLo := inp.addrLo
      //outp := inp
      outp.mainNonBurstInfo.infoShared := inp.mainNonBurstInfo.infoShared

      //outp.byteEn.allowOverride
      outp.data.allowOverride
      //outp.byteEn := myCalc.io.byteEn
      outp.data := myCalc.io.shiftedData
      
      if (outp.mainBurstInfo != null) {
        outp.mainBurstInfo := inp.mainBurstInfo
      }
      //if (outp.cacheInfo != null) {
      //  outp.cacheInfo := inp.cacheInfo
      //}
      if (outp.txnCnt != null) {
        outp.txnCnt := inp.txnCnt
      }
    }
  )
}

//case class LcvBusRdDataShiftIo(
//  busCfg: LcvBusConfig
//) extends Bundle {
//  //--------
//  require(!busCfg.haveByteEn)
//  //--------
//  val addr 
//  //--------
//}


case class LcvBusByteEnAdapterConfig(
  loBusCfg: LcvBusConfig,
) {
  require(!loBusCfg.haveByteEn)
  require(
    //!loBusCfg.allowBurst
    loBusCfg.burstKind == LcvBusBurstKind.NoBurst
  )
  val hiBusCfg = LcvBusConfig(
    mainCfg=(
      loBusCfg.mainCfg.mkCopyWithByteEn()
      //if (!loBusCfg.haveByteEn) (
      //  loBusCfg.mainCfg.mkCopyWithByteEn()
      //) else (
      //  loBusCfg.mainCfg.mkCopyWithoutByteEn()
      //)
    ),
    cacheCfg=loBusCfg.cacheCfg
  )
}

case class LcvBusByteEnAdapterIo(
  cfg: LcvBusByteEnAdapterConfig
) extends Bundle {
  val loBus = slave(LcvBusIo(cfg=cfg.loBusCfg))
  val hiBus = master(LcvBusIo(cfg=cfg.hiBusCfg))
  //val loH2dBus = slave(Stream(LcvBusH2dPayload(cfg=cfg.loBusCfg)))
  //val hiH2dBus = master(Stream(LcvBusH2dPayload(cfg=cfg.hiBusCfg)))
}

//private[libcheesevoyage] case class LcvBusByteEnToNonByteEnAdapter(
//  cfg: LcvBusByteEnAdapterConfig
//) extends Component {
//  //--------
//  val io = LcvBusByteEnAdapterIo(cfg=cfg)
//  //--------
//}

//private[libcheesevoyage] case class LcvBusNonByteEnToByteEnAdapter(
//  cfg: LcvBusByteEnAdapterConfig
//) extends Component {
//  //--------
//  val io = LcvBusByteEnAdapterIo(cfg=cfg)
//  //--------
//}

case class LcvBusSlowNonBurstingByteEnAdapter(
  cfg: LcvBusByteEnAdapterConfig
) extends Component {
  val io = LcvBusByteEnAdapterIo(cfg=cfg)

  def myLoH2dStm = io.loBus.h2dBus
  def myLoD2hStm = io.loBus.d2hBus
  def myHiH2dStm = io.hiBus.h2dBus
  def myHiD2hStm = io.hiBus.d2hBus

  myLoH2dStm.ready := False
  myLoD2hStm.valid := False
  myLoD2hStm.payload := myLoD2hStm.payload.getZero
  myHiD2hStm.ready := False
  myHiH2dStm.valid := False
  myHiH2dStm.payload := myHiH2dStm.payload.getZero

  object State
  extends SpinalEnum(defaultEncoding=binarySequential) {
    val
      IDLE,
      //LO_BUS_RD,
      //LO_BUS_WR
      WAIT_FINISH
      = newElement();
  }

  val rState = (
    Reg(State())
    init(State.IDLE)
  )

  val rSavedLoH2dPayload = (
    Reg(cloneOf(myLoH2dStm.payload))
    init(myLoH2dStm.payload.getZero)
  )
  //val rSavedHiH2dPayload = (
  //  Reg(cloneOf(myHiH2dStm.payload))
  //  init(myHiH2dStm.payload.getZero)
  //)

  val myH2dStmAdapter = LcvBusH2dShiftedDataEtcStreamAdapter(
    cfg=LcvBusH2dShiftedDataEtcStreamAdapterConfig(
      loBusCfg=cfg.loBusCfg
    )
  )
  val myD2hStmAdapter = LcvBusD2hShiftedDataEtcStreamAdapter(
    cfg=LcvBusD2hShiftedDataEtcStreamAdapterConfig(
      busCfg=cfg.loBusCfg
    )
  )
  myH2dStmAdapter.io.loH2dBus.valid := False
  myH2dStmAdapter.io.loH2dBus.payload := (
    myH2dStmAdapter.io.loH2dBus.payload.getZero
  )
  myH2dStmAdapter.io.hiH2dBus.ready := False
  myD2hStmAdapter.io.loD2hBus.valid := False
  myD2hStmAdapter.io.loD2hBus.payload := (
    myD2hStmAdapter.io.loD2hBus.payload.getZero
  )
  myD2hStmAdapter.io.hiD2hBus.ready := False

  switch (rState) {
    is (State.IDLE) {
      rSavedLoH2dPayload := myLoH2dStm.payload
      //rSavedHiH2dPayload := myHiH2dStm.payload
      myH2dStmAdapter.io.loH2dBus << myLoH2dStm
      myHiH2dStm << myH2dStmAdapter.io.hiH2dBus
      when (myLoH2dStm.fire) {
        rState := State.WAIT_FINISH
      }
      //switch (
      //  myLoH2dStm.valid
      //  //myLoH2dStm.fire
      //  ## myLoH2dStm.isWrite
      //) {
      //  is (B"10") {
      //    //myLoH2dStm.ready := True
      //    rState := State.LO_BUS_RD
      //  }
      //  is (B"11") {
      //    //myLoH2dStm.ready := True
      //    rState := State.LO_BUS_WR
      //  }
      //  default {
      //  }
      //}
      //when (myLoH2dStm.valid) {
      //  myLoH2dStm.ready := True
      //  when (!myLoH2dStm.isWrite) {
      //    rState := State.LO_BUS_RD
      //  } otherwise {
      //    rState := State.LO_BUS_WR
      //  }
      //}
    }
    //is (State.LO_BUS_RD) {
    //}
    //is (State.LO_BUS_WR) {
    //  myH2dStmAdapter.io.loH2dBus
    //}
    is (State.WAIT_FINISH) {
      //myD2hStmAdapter.io.loD2hBus << myHiD2hStm
      myHiD2hStm.translateInto(myD2hStmAdapter.io.loD2hBus)(
        dataAssignment=(outp, inp) => {
          outp.mainNonBurstInfo.infoShared := (
            inp.mainNonBurstInfo.infoShared
          )
          outp.mainNonBurstInfo.infoByteSizeEtc.byteSize := (
            rSavedLoH2dPayload.mainNonBurstInfo.infoByteSizeEtc.byteSize
          )
          outp.mainNonBurstInfo.infoByteSizeEtc.addrLo := (
            rSavedLoH2dPayload.addr(
              //cfg.loBusCfg.byteSizeWidth - 1 downto 0
              cfg.loBusCfg.addrLoWidth - 1 downto 0
            )
          )
        }
      )
      myLoD2hStm << myD2hStmAdapter.io.hiD2hBus
      when (myLoD2hStm.fire) {
        rState := State.IDLE
      }
    }
  }
}

object LcvBusSlowNonBurstingByteEnAdapterSpinalConfig {
  def spinal = SpinalConfig(
    targetDirectory="hw/gen",
    defaultConfigForClockDomains=ClockDomainConfig(
      resetActiveLevel=HIGH,
      resetKind=BOOT,
    )
  )
}
object LcvBusSlowNonBurstingByteEnAdapterToVerilog extends App {
  LcvBusSlowNonBurstingByteEnAdapterSpinalConfig.spinal.generateVerilog{
    val top = LcvBusSlowNonBurstingByteEnAdapter(
      cfg=LcvBusByteEnAdapterConfig(
        loBusCfg=LcvBusConfig(
          mainCfg=LcvBusMainConfig(
            dataWidth=32,
            addrWidth=32,
            //allowBurst=false,
            burstKind=LcvBusBurstKind.NoBurst,
            burstAlwaysMaxSize=false,
            srcWidth=1,
            haveByteEn=false,
            keepByteSize=false,
          )
        )
      )
    )
    //val top = LcvBusCache(
    //  cfg=LcvBusCacheBusPairConfig(
    //    mainCfg=LcvBusMainConfig(
    //      dataWidth=32,
    //      addrWidth=32,
    //      allowBurst=false,
    //      burstAlwaysMaxSize=false,
    //      srcWidth=1,
    //      haveByteEn=false,
    //      keepByteSize=false,
    //    ),
    //    loBusCacheCfg=LcvBusCacheConfig(
    //      kind=LcvCacheKind.D,
    //      lineSizeBytes=64,
    //      depthWords=1024,
    //      numCpus=1,
    //    ),
    //    hiBusCacheCfg=(
    //      //Some(LcvBusCacheConfig(
    //      //  kind=LcvCacheKind.Shared,
    //      //  lineSizeBytes=64,
    //      //  depthWords=2048,
    //      //  numCpus=2,
    //      //))
    //      None
    //    )
    //  )
    //)
    //val top = LcvBusNonCoherentDataCacheWithSdramCtrl(
    //  sdramCtrlCfg=LcvBusSdramCtrlConfig(
    //    clkRate=100.0 MHz,
    //    shortDqmToA12A11=true,
    //  )
    //)
    top
  }
}

//// This module is slow in terms of clock cycles.
//// This module is mainly useful for debugging purposes.
//case class LcvBusSlowWithNoBurstingByteEnAdapter(
//  cfg: LcvBusByteEnAdapterConfig
//) extends Component {
//  //--------
//  val io = LcvBusByteEnAdapterIo(cfg=cfg)
//  //--------
//  //--------
//  def myLoH2dStm = io.loBus.h2dBus
//  def myLoD2hStm = io.loBus.d2hBus
//  def myHiH2dStm = io.hiBus.h2dBus
//  def myHiD2hStm = io.hiBus.d2hBus
//
//  myLoH2dStm.ready := False
//  myLoD2hStm.valid := False
//  myLoD2hStm.payload := myLoD2hStm.payload.getZero
//
//  //io.outpChar.setAsReg() init(io.outpChar.getZero)
//  //io.outpChar := io.outpChar.getZero
//  //io.outpChar.simPublic()
//
//  myHiH2dStm.valid := False
//  myHiH2dStm.payload := myHiH2dStm.payload.getZero
//
//  //--------
//  object State
//  extends SpinalEnum(defaultEncoding=binarySequential) {
//    val
//      IDLE,
//      LO_BUS_RD,
//      LO_BUS_WR
//      = newElement();
//  }
//  val rState = (
//    Reg(State())
//    init(State.IDLE)
//  )
//
//  val rSavedH2dPayload = (
//    Reg(
//      cloneOf(myLoH2dStm.payload),
//      init=myLoH2dStm.payload.getZero
//    )
//  )
//
//  switch (rState) {
//    is (State.IDLE) {
//      rSavedH2dPayload := myLoH2dStm.payload
//
//      switch (
//        myLoH2dStm.valid
//        ## myLoH2dStm.isWrite
//      ) {
//        is (B"10") {
//          myLoH2dStm.ready := True
//          rState := State.LO_BUS_RD
//        }
//        is (B"11") {
//          myLoH2dStm.ready := True
//          rState := State.LO_BUS_WR
//        }
//        default {
//        }
//      }
//    }
//    is (State.LO_BUS_RD) {
//      myLoD2hStm.valid := True
//      myLoD2hStm.src := rSavedH2dPayload.src
//      when (myLoD2hStm.fire) {
//        rState := State.IDLE
//      }
//    }
//    is (State.LO_BUS_WR) {
//      myLoD2hStm.valid := True
//      myLoD2hStm.src := rSavedH2dPayload.src
//      when (myLoD2hStm.fire) {
//        rState := State.IDLE
//      }
//    }
//  }
//}
