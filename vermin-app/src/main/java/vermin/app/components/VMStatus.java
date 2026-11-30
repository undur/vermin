package vermin.app.components;

import ng.appserver.NGContext;
import ng.appserver.templating.NGComponent;
import vermin.core.Build;

/**
 * A badge for a build's status
 */
public class VMStatus extends NGComponent {

	public VMStatus( NGContext context ) {
		super( context );
	}

	@Override
	public boolean synchronizesVariablesWithBindings() {
		return false;
	}

	private Build build() {
		return (Build)valueForBinding( "build" );
	}

	public String label() {
		return build() == null ? "never built" : build().status().name().toLowerCase();
	}

	public String cssClass() {
		final String color = build() == null ? "secondary" : switch( build().status() ) {
			case SUCCESS -> "green";
			case FAILURE -> "red";
			case RUNNING -> "blue";
			case QUEUED -> "azure";
			case CANCELLED, INTERRUPTED -> "orange";
		};

		return "badge bg-%s-lt".formatted( color );
	}
}
