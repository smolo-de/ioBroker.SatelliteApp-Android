package com.example.ava.esphome.services

import com.example.esphomeproto.api.ExecuteServiceRequest
import com.example.esphomeproto.api.ListEntitiesServicesResponse
import com.example.esphomeproto.api.SupportsResponseType
import com.example.esphomeproto.api.listEntitiesServicesArgument
import com.example.esphomeproto.api.listEntitiesServicesResponse
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import java.util.concurrent.CopyOnWriteArrayList

/** User-defined actions of the device: announced in the entity list, called by `ExecuteServiceRequest`. */
interface ServiceRegistry {
    /**
     * Adds an action. Register before the device starts: a client sees the action the next time it
     * lists entities. A second action with the same name (or the same key) is rejected.
     */
    fun register(service: UserService)
}

/** The [ServiceRegistry] the device uses; [listEntities] and [execute] are called by `EspHomeDevice`. */
class UserServiceRegistry : ServiceRegistry {
    private val services = CopyOnWriteArrayList<UserService>()

    /** The registered actions, in registration order. */
    val all: List<UserService> get() = services.toList()

    @Synchronized
    override fun register(service: UserService) {
        require(services.none { it.name == service.name || it.key == service.key }) {
            "User service ${service.name} is already registered (or its key collides)"
        }
        services += service
    }

    /** One `ListEntitiesServicesResponse` per action, with the typed argument list. */
    fun listEntities(): List<ListEntitiesServicesResponse> = services.map { service ->
        listEntitiesServicesResponse {
            name = service.name
            key = service.key
            supportsResponse = SupportsResponseType.SUPPORTS_RESPONSE_NONE
            args += service.args.map {
                listEntitiesServicesArgument {
                    name = it.name
                    type = it.type.proto
                }
            }
        }
    }

    /**
     * Runs the action [request] names. Unknown keys are ignored; a handler that throws is logged.
     * @return true if an action was found (whether or not its handler succeeded)
     */
    suspend fun execute(request: ExecuteServiceRequest): Boolean {
        val service = services.firstOrNull { it.key == request.key } ?: run {
            Timber.w("ExecuteServiceRequest for unknown key ${request.key}: ignored")
            return false
        }
        val call = ServiceCall.decode(service.args, request.argsList)
        try {
            service.handler(call)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "User service ${service.name} failed ($call)")
        }
        return true
    }
}
