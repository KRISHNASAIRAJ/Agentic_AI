package com.jupiterconnect.auth

import com.jupiterconnect.sync.SupabaseClient

/** Result of a sign-in attempt, independent of the auth provider. */
sealed interface AuthResult {
    data object Success : AuthResult
    data class Failure(val message: String) : AuthResult
}

/**
 * Auth is behind an interface so the provider can be swapped without touching
 * the login UI. The app's cloud is Supabase, so this implementation keeps the
 * existing accounts and tokens; a Firebase one only needs to implement this.
 */
interface AuthRepository {
    fun isSignedIn(): Boolean
    suspend fun signIn(email: String, password: String): AuthResult
    fun signOut()
}

class SupabaseAuthRepository : AuthRepository {
    override fun isSignedIn(): Boolean = SupabaseClient.currentEmail() != null

    override suspend fun signIn(email: String, password: String): AuthResult {
        val error = SupabaseClient.signIn(email, password)
        return if (error == null) AuthResult.Success else AuthResult.Failure(error)
    }

    override fun signOut() = SupabaseClient.signOut()
}
