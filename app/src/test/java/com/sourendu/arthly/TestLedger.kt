package com.sourendu.arthly

import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.domain.repository.BillRepository
import com.sourendu.arthly.model.domain.repository.CycleRepository
import com.sourendu.arthly.model.domain.repository.FundRepository
import com.sourendu.arthly.model.domain.repository.LedgerRepository
import com.sourendu.arthly.model.domain.repository.PlanRepository
import com.sourendu.arthly.model.repository.BillRepositoryImpl
import com.sourendu.arthly.model.repository.CycleRepositoryImpl
import com.sourendu.arthly.model.repository.FundRepositoryImpl
import com.sourendu.arthly.model.repository.LedgerRepositoryImpl
import com.sourendu.arthly.model.repository.PlanRepositoryImpl

/** Every repository behind one name, so a scenario reads as one ledger. Test-only. */
class TestLedger(
    val cycles: CycleRepository,
    val plan: PlanRepository,
    val ledger: LedgerRepository,
    val bills: BillRepository,
    val funds: FundRepository
) : CycleRepository by cycles,
    PlanRepository by plan,
    LedgerRepository by ledger,
    BillRepository by bills,
    FundRepository by funds {

    companion object {
        /** Wired the way Hilt wires the app. */
        fun create(db: ArthlyDatabase, time: TimeProvider): TestLedger {
            val plan = PlanRepositoryImpl(db, time)
            val ledger = LedgerRepositoryImpl(db, time)
            return TestLedger(
                cycles = CycleRepositoryImpl(db, time),
                plan = plan,
                ledger = ledger,
                bills = BillRepositoryImpl(db, time, plan),
                funds = FundRepositoryImpl(db, plan, ledger)
            )
        }
    }
}
