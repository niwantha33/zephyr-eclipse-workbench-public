# SPDX-License-Identifier: Apache-2.0
"""Check the installed Hardware Studio/Configuration Studio registration contract."""

UI = 'io.github.niwantha33.zew.ui.'
COMMAND = 'io.github.niwantha33.zew.'

# These are persisted Eclipse view identities, not display labels.
VIEWS = {
    'hardwareStudio': ('HardwareStudioView', 'true'),
    'physicalHardwareStudio': ('HardwareStudioView', 'true'),
    'configurationHome': ('ConfigurationHomeView', 'true'),
    'configurationStudio': ('ConfigurationStudioView', 'false'),
    'dtsGraph': ('DtsGraphView', 'true'),
}
HANDLERS = {
    'hardwareStudio': 'HardwareStudioHandler',
    'physicalHardwareStudio': 'HardwareStudioHandler',
    'configurationStudio': 'ConfigurationStudioHandler',
    'projectConfiguration': 'ConfigurationStudioHandler',
}


def require_registration(elements, key, identifier, expected):
    matches = [element for element in elements if element.get(key) == identifier]
    if len(matches) != 1 or any(matches[0].get(k) != v for k, v in expected.items()):
        raise ValueError('Missing, duplicate or incorrect Eclipse registration: ' + identifier)


def verify_studio_registrations(plugin, archive_names):
    """Read-only checks on the actual packaged plugin.xml and class entries."""
    views = plugin.findall("./extension[@point='org.eclipse.ui.views']/view")
    commands = plugin.findall("./extension[@point='org.eclipse.ui.commands']/command")
    handlers = plugin.findall("./extension[@point='org.eclipse.ui.handlers']/handler")
    classes = set(archive_names)
    for name, (cls, restorable) in VIEWS.items():
        require_registration(views, 'id', UI + name,
                             {'class': UI + cls, 'restorable': restorable})
        if (UI + cls).replace('.', '/') + '.class' not in classes:
            raise ValueError('Missing packaged Studio view class: ' + cls)
    for name, cls in HANDLERS.items():
        require_registration(commands, 'id', COMMAND + name, {})
        require_registration(handlers, 'commandId', COMMAND + name, {'class': UI + cls})
        if (UI + cls).replace('.', '/') + '.class' not in classes:
            raise ValueError('Missing packaged Studio handler class: ' + cls)
