package cafe.woden.ircclient.ui.servertree.composition;

import cafe.woden.ircclient.ui.servertree.coordinator.ServerTreeChannelStateCoordinator;
import cafe.woden.ircclient.ui.servertree.coordinator.ServerTreeTargetRemoval;
import cafe.woden.ircclient.ui.servertree.interaction.ServerTreeRowInteractionHandler;
import cafe.woden.ircclient.ui.servertree.mutation.ServerTreeEnsureNodeLeafInserter;
import cafe.woden.ircclient.ui.servertree.resolver.ServerTreeEnsureNodeParentResolver;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeRemovedServers;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeDetachedWarningClickHandler;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeServerActionOverlay;

/** Container for state and interaction collaborators wired during server tree construction. */
public record ServerTreeStateInteractionCollaborators(
    ServerTreeServerActionOverlay serverActionOverlay,
    ServerTreeRemovedServers removedServers,
    ServerTreeChannelStateCoordinator channelStateCoordinator,
    ServerTreeEnsureNodeParentResolver ensureNodeParentResolver,
    ServerTreeEnsureNodeLeafInserter ensureNodeLeafInserter,
    ServerTreeEnsureNodeLeafInserter.Context ensureNodeLeafInserterContext,
    ServerTreeTargetRemoval targetRemoval,
    ServerTreeDetachedWarningClickHandler detachedWarningClickHandler,
    ServerTreeRowInteractionHandler rowInteractionHandler) {}
