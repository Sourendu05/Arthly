package com.sourendu.arthly.model.repository

import com.sourendu.arthly.model.database.AccountEntity
import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.domain.Account
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.repository.AccountRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccountRepositoryImpl @Inject constructor(
    db: ArthlyDatabase
) : AccountRepository {

    private val dao = db.dao()

    override fun getAccounts(): Flow<List<Account>> =
        dao.getAllAccounts().map { rows -> rows.map { it.toDomain() } }

    override suspend fun addAccount(name: String, type: AccountType, initialBalancePaise: Long): String {
        val id = UUID.randomUUID().toString()
        dao.insertAccount(AccountEntity(id, name, type, initialBalancePaise))
        return id
    }
}
